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
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification("Piyasa taraması başlatılıyor…"))
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        prefs.edit().putBoolean("bot_active", true).apply()

        if (!loopStarted) {
            loopStarted = true
            scope.launch {
                while (isActive) {
                    try {
                        val coins = withContext(Dispatchers.IO) { fetchCoins() }
                        runPaperCycle(coins)
                        val now = System.currentTimeMillis()
                        prefs.edit()
                            .putInt("bg_coin_count", coins.size)
                            .putLong("bg_last_scan", now)
                            .putString("bg_error", "")
                            .apply()
                        notificationManager.notify(NOTIFICATION_ID, buildNotification("${coins.size} USDT paritesi tarandı • Sanal bot aktif"))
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

    private fun runPaperCycle(coins: List<Coin>) {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        var cash = prefs.getFloat("bg_cash", 10000f).toDouble()
        val positions = decodePositions(prefs.getString("bg_positions", "[]") ?: "[]").toMutableList()
        val history = JSONArray(prefs.getString("bg_history", "[]") ?: "[]")
        val priceMap = coins.associateBy { it.symbol }

        positions.toList().forEach { p ->
            val current = priceMap[p.symbol]?.price ?: return@forEach
            val changePct = (current / p.entry - 1.0) * 100.0
            if (changePct >= 3.0 || changePct <= -2.0) {
                val pnl = (current - p.entry) * p.qty
                cash += current * p.qty
                history.put(JSONObject().put("symbol", p.symbol).put("pnl", pnl).put("percent", changePct).put("closedAt", System.currentTimeMillis()))
                positions.remove(p)
            }
        }

        val marketValue = positions.sumOf { p -> p.qty * (priceMap[p.symbol]?.price ?: p.entry) }
        val equity = cash + marketValue
        val candidates = coins.filter { it.score >= 72 && it.change > 0.8 && it.volume > 2_000_000 }
        candidates.forEach { c ->
            // Aynı coinde açık pozisyon olması yeni alımı engellemez.
            // Botun her 30 saniyede kontrolsüz biçimde alım yapmasını önlemek için
            // aynı coin için en az 5 dakika ara verilir.
            val existingIndex = positions.indexOfFirst { it.symbol == c.symbol }
            val hasRoomForNewSymbol = existingIndex >= 0 || positions.size < 5
            val lastBuyAt = prefs.getLong("bg_last_buy_${c.symbol}", 0L)
            val addBuyCooldownPassed = System.currentTimeMillis() - lastBuyAt >= 5 * 60 * 1000L
            val userTradeLimit = prefs.getFloat("bot_trade_limit", 0f).toDouble()
            if (hasRoomForNewSymbol && addBuyCooldownPassed && cash >= 10.0 && c.price > 0.0 && userTradeLimit >= 10.0) {
                // Dengeli profil: kullanıcı limitini aşma ve tek işlemde öz sermayenin %2'sinden fazlasını kullanma.
                val stake = min(min(cash, userTradeLimit), max(0.0, equity * 0.02))
                if (stake >= 10.0) {
                    val addedQty = stake / c.price
                    if (existingIndex >= 0) {
                        val old = positions[existingIndex]
                        val combinedQty = old.qty + addedQty
                        val averageEntry = ((old.entry * old.qty) + stake) / combinedQty
                        positions[existingIndex] = old.copy(entry = averageEntry, qty = combinedQty)
                    } else {
                        positions.add(Position(c.symbol, c.price, addedQty, System.currentTimeMillis()))
                    }
                    cash -= stake
                    prefs.edit().putLong("bg_last_buy_${c.symbol}", System.currentTimeMillis()).apply()
                }
            }
        }

        prefs.edit()
            .putFloat("bg_cash", cash.toFloat())
            .putString("bg_positions", encodePositions(positions))
            .putString("bg_history", history.toString())
            .putInt("bg_open_count", positions.size)
            .putInt("bg_closed_count", history.length())
            .apply()
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Kripto Trade Pro • Sanal Bot")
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
        getSharedPreferences("paper", MODE_PRIVATE).edit()
            .putBoolean("bot_active", false)
            .apply()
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
