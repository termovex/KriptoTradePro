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
import kotlin.math.max
import kotlin.math.min

/**
 * Paper-only strategy engine.
 * Uses the app's existing public Binance USDT 24h ticker feed.
 * It NEVER sends orders to an exchange.
 */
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
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KriptoTradePro:PaperBot")
        wakeLock?.setReferenceCounted(false)
        wakeLock?.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification("Sanal bot başlatılıyor…"))
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        prefs.edit().putBoolean("bot_active", true).apply()

        if (!loopStarted) {
            loopStarted = true
            scope.launch {
                while (isActive) {
                    try {
                        val coins = withContext(Dispatchers.IO) { fetchCoins() }
                        val result = runPaperStrategy(prefs, coins)
                        val now = System.currentTimeMillis()
                        prefs.edit()
                            .putInt("bg_coin_count", coins.size)
                            .putLong("bg_last_scan", now)
                            .putString("bg_error", "")
                            .putString("bg_bot_last_action", result.message)
                            .putLong("bg_bot_last_action_at", now)
                            .apply()
                        notificationManager.notify(
                            NOTIFICATION_ID,
                            buildNotification("${coins.size} USDT paritesi • ${result.message}")
                        )
                    } catch (e: Exception) {
                        prefs.edit().putString("bg_error", e.message ?: "Bağlantı hatası").apply()
                        notificationManager.notify(NOTIFICATION_ID, buildNotification("Veri alınamadı • yeniden denenecek"))
                    }
                    delay(30_000)
                }
            }
        }
        return START_STICKY
    }

    private data class CycleResult(val message: String)

    private fun runPaperStrategy(prefs: android.content.SharedPreferences, coins: List<Coin>): CycleResult {
        var cash = prefs.getFloat("bg_cash", prefs.getFloat("bg_initial_cash", 10000f)).toDouble()
        var positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]").toMutableList()
        val now = System.currentTimeMillis()
        val prices = coins.associateBy { it.symbol }
        val feeRate = 0.0025 // illustrative paper fee: 0.25% per side
        val history = try { JSONArray(prefs.getString("bg_history", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        var actionCount = 0
        var lastMessage = "Sinyal bekleniyor"

        // Daily loss guard: pause new entries after 3% realized paper loss from day's starting equity.
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(now))
        val storedDay = prefs.getString("bg_bot_day", "")
        if (storedDay != day) {
            val markedValue = positions.sumOf { p -> p.qty * (prices[p.symbol]?.price ?: p.entry) }
            prefs.edit().putString("bg_bot_day", day)
                .putFloat("bg_bot_day_start_equity", (cash + markedValue).toFloat())
                .putFloat("bg_bot_day_realized", 0f).apply()
        }
        var realizedToday = prefs.getFloat("bg_bot_day_realized", 0f).toDouble()
        val dayStart = prefs.getFloat("bg_bot_day_start_equity", 10000f).toDouble().coerceAtLeast(1.0)
        val dailyLossLimit = dayStart * 0.03

        // Exit rules are evaluated before new entries.
        val remaining = mutableListOf<Position>()
        for (p in positions) {
            val current = prices[p.symbol]?.price
            if (current == null || current <= 0.0) { remaining.add(p); continue }
            val grossPnl = (current - p.entry) * p.qty
            val pct = (current / p.entry - 1.0) * 100.0
            val exitReason = when {
                pct <= -2.0 -> "STOP-LOSS"
                pct >= 3.0 -> "KÂR AL"
                pct <= -1.5 -> "MOMENTUM ÇIKIŞI"
                else -> null
            }
            if (exitReason == null) { remaining.add(p); continue }
            val proceeds = current * p.qty
            val exitFee = proceeds * feeRate
            val entryFee = (p.entry * p.qty) * feeRate
            val netPnl = grossPnl - entryFee - exitFee
            cash += proceeds - exitFee
            realizedToday += netPnl
            history.put(JSONObject()
                .put("symbol", p.symbol).put("pnl", netPnl)
                .put("percent", pct).put("closedAt", now)
                .put("reason", exitReason).put("source", "AUTO_PAPER"))
            // Prevent immediate re-entry into the same symbol after an exit.
            prefs.edit().putLong("bg_bot_exit_${p.symbol}", now).apply()
            actionCount++
            lastMessage = "${p.symbol} satıldı • $exitReason"
        }
        positions = remaining

        val equity = cash + positions.sumOf { p -> p.qty * (prices[p.symbol]?.price ?: p.entry) }
        val lossLimitReached = realizedToday <= -dailyLossLimit
        if (!lossLimitReached && positions.size < 3) {
            val candidates = coins.asSequence()
                .filter { it.price > 0.0 && it.score >= 72 && it.change in 1.0..7.0 && it.volume >= 2_000_000.0 }
                .filter { c -> positions.none { it.symbol == c.symbol } }
                .filter { c -> now - prefs.getLong("bg_bot_exit_${c.symbol}", 0L) >= 60L * 60L * 1000L }
                .sortedWith(compareByDescending<Coin> { it.score }.thenByDescending { it.volume })
                .toList()
            val candidate = candidates.firstOrNull()
            if (candidate != null) {
                val stake = min(cash, equity * 0.02).coerceAtLeast(0.0)
                if (stake >= 10.0) {
                    val entryFee = stake * feeRate
                    val investable = stake - entryFee
                    val qty = investable / candidate.price
                    positions.add(Position(candidate.symbol, candidate.price, qty, now))
                    cash -= stake
                    actionCount++
                    lastMessage = "${candidate.symbol} sanal alındı • puan ${candidate.score}"
                }
            } else if (actionCount == 0) lastMessage = "Uygun alım sinyali yok • beklemede"
        } else if (lossLimitReached && actionCount == 0) {
            lastMessage = "Günlük zarar limiti doldu • yeni alım durduruldu"
        }

        val closedCount = history.length()
        prefs.edit()
            .putFloat("bg_cash", cash.toFloat())
            .putString("bg_positions", encodePositions(positions))
            .putString("bg_history", history.toString())
            .putInt("bg_closed_count", closedCount)
            .putFloat("bg_bot_day_realized", realizedToday.toFloat())
            .putInt("bg_bot_actions_today", if (storedDay == day) prefs.getInt("bg_bot_actions_today", 0) + actionCount else actionCount)
            .putLong("bg_bot_last_trade_at", if (actionCount > 0) now else prefs.getLong("bg_bot_last_trade_at", 0L))
            .apply()
        return CycleResult(lastMessage)
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("KriptoTradePro • SANAL BOT")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Kripto Trade Pro Bot", NotificationManager.IMPORTANCE_LOW)
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        getSharedPreferences("paper", MODE_PRIVATE).edit().putBoolean("bot_active", false).apply()
        wakeLock?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.kriptotradepro.STOP_BOT"
        private const val CHANNEL_ID = "kripto_trade_pro_background"
        private const val NOTIFICATION_ID = 7301
    }
}

internal fun encodePositions(positions: List<Position>): String {
    val array = JSONArray()
    positions.forEach { p ->
        array.put(JSONObject().put("symbol", p.symbol).put("entry", p.entry).put("qty", p.qty).put("openedAt", p.openedAt))
    }
    return array.toString()
}

internal fun decodePositions(raw: String): List<Position> {
    val array = JSONArray(raw)
    return (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val symbol = o.optString("symbol")
        val entry = o.optDouble("entry", 0.0)
        val qty = o.optDouble("qty", 0.0)
        if (symbol.isBlank() || entry <= 0 || qty <= 0) null
        else Position(symbol, entry, qty, o.optLong("openedAt"))
    }
}
