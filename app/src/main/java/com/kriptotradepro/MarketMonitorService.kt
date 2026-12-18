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
                        // Tarama servisi portföyü değiştirmez; sanal alım/satım yalnızca kullanıcı eylemiyle yapılır.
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
