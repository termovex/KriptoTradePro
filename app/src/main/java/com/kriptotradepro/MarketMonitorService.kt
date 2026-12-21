package com.kriptotradepro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Paper-only market engine. It never calls Paribu order endpoints. */
class MarketMonitorService : Service() {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private var wakeLock: PowerManager.WakeLock? = null
    private var loopStarted = false
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        createChannel()
        val power = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KriptoTradePro:MarketMonitor")
        wakeLock?.setReferenceCounted(false)
        wakeLock?.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val scanOnly = intent?.action == ACTION_SCAN_ONLY
        startForeground(NOTIFICATION_ID, buildNotification(if (scanOnly) "Tek seferlik tarama yapılıyor…" else "Sanal bot başlatılıyor…"))
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        if (!scanOnly) prefs.edit().putBoolean("bot_active", true).apply()
        if (scanOnly) {
            val serviceWasAlreadyRunning = loopStarted
            scope.launch {
                try {
                    val coins = withContext(Dispatchers.IO) { fetchCoins() }
                    val result = runPaperBotCycle(prefs, coins, allowTrades = false)
                    prefs.edit().putInt("bg_coin_count", coins.size).putLong("bg_last_scan", System.currentTimeMillis())
                        .putString("bg_error", "").putString("bg_bot_status", result).apply()
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(result))
                } catch (e: Exception) {
                    prefs.edit().putString("bg_error", e.message ?: "Bağlantı hatası").apply()
                } finally { if (!serviceWasAlreadyRunning) stopSelf() }
            }
            return if (serviceWasAlreadyRunning) START_STICKY else START_NOT_STICKY
        }
        if (!loopStarted) {
            loopStarted = true
            scope.launch {
                while (isActive) {
                    try {
                        val coins = withContext(Dispatchers.IO) { fetchCoins() }
                        val result = runPaperBotCycle(prefs, coins)
                        val now = System.currentTimeMillis()
                        prefs.edit().putInt("bg_coin_count", coins.size).putLong("bg_last_scan", now)
                            .putString("bg_error", "").putString("bg_bot_status", result).apply()
                        notificationManager.notify(NOTIFICATION_ID, buildNotification(result))
                    } catch (e: Exception) {
                        prefs.edit().putString("bg_error", e.message ?: "Bağlantı hatası").apply()
                        notificationManager.notify(NOTIFICATION_ID, buildNotification("Bağlantı bekleniyor • Yeniden denenecek"))
                    }
                    delay(30_000)
                }
            }
        }
        return START_STICKY
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("Kripto Trade Pro • Sanal Bot")
            .setContentText(message).setSmallIcon(android.R.drawable.ic_popup_sync).setOngoing(true)
            .setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_SERVICE).build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Kripto Trade Pro Bot", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onDestroy() {
        getSharedPreferences("paper", MODE_PRIVATE).edit().putBoolean("bot_active", false).apply()
        wakeLock?.let { if (it.isHeld) it.release() }
        scope.cancel(); super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.kriptotradepro.STOP_BOT"
        const val ACTION_SCAN_ONLY = "com.kriptotradepro.SCAN_ONLY"
        private const val CHANNEL_ID = "kripto_trade_pro_background"
        private const val NOTIFICATION_ID = 7301
    }
}

private const val PAPER_FEE_RATE = 0.001 // illustrative 0.10% per side in simulation

private fun runPaperBotCycle(prefs: android.content.SharedPreferences, coins: List<Coin>, allowTrades: Boolean = true): String {
    if (!prefs.getBoolean("bot_config_approved", false)) return "Ayarlar > Genel bölümünde bot ayarlarını kaydet ve onayla"
    val editor = prefs.edit()
    var cash = prefs.getFloat("bg_cash", prefs.getFloat("bg_initial_cash", 10000f)).toDouble()
    val initial = prefs.getFloat("bg_initial_cash", 10000f).toDouble().coerceAtLeast(1.0)
    val maxAutoCapital = prefs.getFloat("crypto_bot_capital", (initial * 0.50).toFloat()).toDouble().coerceAtLeast(0.0)
    val maxPositions = prefs.getInt("bot_max_positions", 5).coerceIn(1, 50)
    val stopPct = prefs.getFloat("bot_stop_pct", 2f).toDouble().coerceIn(0.5, 20.0)
    val takeProfitPct = prefs.getFloat("bot_take_profit_pct", 5f).toDouble().coerceIn(0.5, 100.0)
    val activatePct = prefs.getFloat("bot_trailing_activate_pct", 3f).toDouble().coerceIn(0.5, 50.0)
    val trailPct = prefs.getFloat("bot_trailing_distance_pct", 1.5f).toDouble().coerceIn(0.2, 20.0)
    val minScore = prefs.getInt("bot_min_score", 72).coerceIn(50, 95)
    val volumeMin = prefs.getFloat("bot_min_volume", 2_000_000f).toDouble().coerceAtLeast(0.0)
    val positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]").toMutableList()
    val history = JSONArray(prefs.getString("bg_history", "[]") ?: "[]")
    val prices = coins.associateBy { it.symbol }
    var sold = 0

    // Manage bot-owned and manually opened positions with the same protective exit rules;
    // manual positions are not auto-sold unless explicitly marked bot-managed.
    val iterator = positions.listIterator()
    while (allowTrades && iterator.hasNext()) {
        val p = iterator.next()
        if (!p.autoManaged) continue
        val price = prices[p.symbol]?.price ?: continue
        val profitPct = (price / p.entry - 1.0) * 100.0
        val trailingOn = p.trailingActive || profitPct >= activatePct
        val peak = maxOf(p.peakPrice, price)
        val stopPrice = if (trailingOn) peak * (1.0 - trailPct / 100.0) else p.entry * (1.0 - stopPct / 100.0)
        if (profitPct >= takeProfitPct || price <= stopPrice) {
            val gross = price * p.qty
            val fee = gross * PAPER_FEE_RATE
            val proceeds = gross - fee
            val cost = p.invested
            val pnl = proceeds - cost
            cash += proceeds
            history.put(JSONObject().put("type", "SELL").put("symbol", p.symbol).put("price", price).put("qty", p.qty).put("amount", proceeds).put("pnl", pnl)
                .put("percent", (pnl / cost) * 100.0).put("timestamp", System.currentTimeMillis()).put("closedAt", System.currentTimeMillis())
                .put("reason", if (profitPct >= takeProfitPct) "TAKE_PROFIT" else if (trailingOn) "TRAILING_STOP" else "STOP_LOSS").put("source", "AUTO"))
            iterator.remove(); sold++
        } else {
            iterator.set(p.copy(peakPrice = peak, trailingActive = trailingOn))
        }
    }

    var bought = 0
    val qualified = coins.asSequence()
        .filter { it.symbol.endsWith("USDT") && it.price > 0.0 && it.score >= minScore }
        .filter { it.change in 0.15..7.0 && it.volume >= volumeMin }
        // Missing weekly/monthly candles must not block an otherwise valid live signal;
        // a known negative trend still excludes the candidate.
        .filter { (it.weeklyChange == null || it.weeklyChange >= 0.0) && (it.monthlyChange == null || it.monthlyChange >= 0.0) }
        .sortedWith(compareByDescending<Coin> { it.score }.thenByDescending { it.volume })
        .toList()
    val watchlist = qualified.take(5)
    editor.putString("bot_watchlist", JSONArray().apply { watchlist.forEach { put(it.symbol) } }.toString())
    val candidates = qualified.filter { c -> positions.none { it.symbol == c.symbol } }

    // Only bot-owned positions consume the automatic bot allocation. Manual buys
    // remain in the same portfolio but must not silently disable the auto trader.
    var autoInvested = positions.filter { it.autoManaged }.sumOf { it.invested }
    for (coin in candidates) {
        if (!allowTrades) break
        if (positions.size >= maxPositions) break
        val remainingAutoCapital = (maxAutoCapital - autoInvested).coerceAtLeast(0.0)
        val slotsLeft = (maxPositions - positions.size).coerceAtLeast(1)
        // Spread the remaining crypto bot allocation across the remaining open-position slots.
        // There is no fixed per-coin percentage cap; manual buys are limited only by available cash.
        val userTradeLimit = prefs.getFloat("bot_trade_limit", 0f).toDouble()
        val currentEquity = cash + positions.sumOf { p -> p.qty * (prices[p.symbol]?.price ?: p.entry) }
        val riskDecision = SharedTradingEngine.evaluate(
            TradeRiskRequest(
                mode = SharedTradingEngine.modeFromPreference(prefs.getString("trading_mode", "VIRTUAL")),
                availableCash = cash,
                equity = currentEquity,
                remainingAllocation = remainingAutoCapital / slotsLeft,
                userTradeLimit = userTradeLimit,
                requestedAmount = remainingAutoCapital / slotsLeft,
                openPositions = positions.size,
                maxOpenPositions = maxPositions,
                emergencyStop = prefs.getBoolean("emergency_stop", false),
                minimumOrder = 1.0
            )
        )
        if (!riskDecision.allowed) break
        val budget = riskDecision.approvedAmount
        val fee = budget * PAPER_FEE_RATE
        val quantity = (budget - fee) / coin.price
        if (quantity <= 0.0) continue
        cash -= budget
        val now = System.currentTimeMillis()
        positions.add(Position(coin.symbol, coin.price, quantity, now, coin.price, false, true, budget))
        history.put(JSONObject().put("type", "BUY").put("symbol", coin.symbol).put("price", coin.price).put("qty", quantity)
            .put("amount", budget).put("timestamp", now).put("source", "AUTO"))
        autoInvested += budget
        bought++
    }

    editor.putFloat("bg_cash", cash.toFloat()).putString("bg_positions", encodePositions(positions))
        .putString("bg_history", history.toString()).putInt("bg_closed_count", (0 until history.length()).count { i -> history.optJSONObject(i)?.optString("type", "SELL") != "BUY" })
        .putInt("bg_auto_open_count", positions.count { it.autoManaged })
        .putInt("bg_auto_buys", prefs.getInt("bg_auto_buys", 0) + bought)
        .putInt("bg_auto_sells", prefs.getInt("bg_auto_sells", 0) + sold).apply()
    val tradeStatus = when {
        !allowTrades -> "SADECE TARAMA • işlem yapılmadı"
        bought > 0 || sold > 0 -> "+$bought alış / -$sold satış"
        positions.size >= maxPositions -> "ALIM BEKLİYOR • açık pozisyon limiti dolu"
        cash < 1.0 -> "ALIM BEKLİYOR • sanal nakit yetersiz"
        autoInvested >= maxAutoCapital -> "ALIM BEKLİYOR • kripto bot bütçesi dolu"
        candidates.isEmpty() -> "ALIM BEKLİYOR • sinyal şartlarını sağlayan coin yok"
        else -> "ALIM BEKLİYOR • sinyal var, bütçe/pozisyon payı yetersiz"
    }
    return "${coins.size} USDT coin tarandı • ${watchlist.size} güçlü aday • ${candidates.size} alım sinyali • ${positions.size}/$maxPositions pozisyon • $tradeStatus"
}

internal fun encodePositions(positions: List<Position>): String {
    val array = JSONArray()
    positions.forEach { p -> array.put(JSONObject().put("symbol", p.symbol).put("entry", p.entry).put("qty", p.qty)
        .put("openedAt", p.openedAt).put("peakPrice", p.peakPrice).put("trailingActive", p.trailingActive).put("autoManaged", p.autoManaged).put("invested", p.invested)) }
    return array.toString()
}

internal fun decodePositions(raw: String): List<Position> {
    val array = JSONArray(raw)
    return (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val symbol = o.optString("symbol"); val entry = o.optDouble("entry", 0.0); val qty = o.optDouble("qty", 0.0)
        if (symbol.isBlank() || entry <= 0 || qty <= 0) null
        else Position(symbol, entry, qty, o.optLong("openedAt"), o.optDouble("peakPrice", entry), o.optBoolean("trailingActive", false), o.optBoolean("autoManaged", false), o.optDouble("invested", entry * qty))
    }
}
