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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Independent TTPS paper-only rotation service. It never submits real orders or transfers. */
class TtpsMonitorService : Service() {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private var wakeLock: PowerManager.WakeLock? = null
    private var loopStarted = false
    private lateinit var manager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "TTPS Sanal Rotasyon", NotificationManager.IMPORTANCE_LOW))
        }
        val power = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KriptoTradePro:TTPS")
        wakeLock?.setReferenceCounted(false)
        wakeLock?.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("paper", MODE_PRIVATE).edit().putBoolean("ttps_active", false).putString("ttps_status", "TTPS kullanıcı tarafından durduruldu.").apply()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification("TTPS başlatılıyor • sanal piyasa taraması"))
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        prefs.edit().putBoolean("ttps_active", true).apply()
        if (!loopStarted) {
            loopStarted = true
            scope.launch {
                while (isActive && prefs.getBoolean("ttps_active", true)) {
                    try {
                        val coins = withContext(Dispatchers.IO) { fetchCoins() }
                        val macro = withContext(Dispatchers.IO) { fetchMacroData() }
                        val status = runTtpsRotationCycle(prefs, coins, macro)
                        prefs.edit().putLong("ttps_last_scan", System.currentTimeMillis())
                            .putString("ttps_status", status).putString("ttps_error", "").apply()
                        manager.notify(NOTIFICATION_ID, notification(status))
                    } catch (e: Exception) {
                        val error = "Tarama hatası: ${e.message ?: "piyasa verisi alınamadı"}. Yeniden denenecek."
                        prefs.edit().putString("ttps_error", e.message ?: "Bilinmeyen hata").putString("ttps_status", error).apply()
                        manager.notify(NOTIFICATION_ID, notification(error))
                    }
                    delay(SCAN_INTERVAL_MS)
                }
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("KriptoTradePro • TTPS")
            .setContentText(message.take(180))
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE).build()

    override fun onDestroy() {
        val prefs = getSharedPreferences("paper", MODE_PRIVATE)
        if (prefs.getBoolean("ttps_active", false)) {
            prefs.edit().putBoolean("ttps_active", false)
                .putString("ttps_status", "Android servisi durdurdu; TTPS yeniden başlatılmalı.").apply()
        }
        wakeLock?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.kriptotradepro.TTPS_START"
        const val ACTION_STOP = "com.kriptotradepro.TTPS_STOP"
        private const val CHANNEL_ID = "ttps_rotation_background"
        private const val NOTIFICATION_ID = 7302
        private const val SCAN_INTERVAL_MS = 5 * 60 * 1000L
    }
}

/** TTPS owns an isolated virtual allocation ledger; it does not buy or sell assets. */
private fun runTtpsRotationCycle(prefs: android.content.SharedPreferences, coins: List<Coin>, macro: MacroData): String {
    val cryptoChange = coins.asSequence().filter { it.volume > 0.0 && it.price > 0.0 }
        .sortedByDescending { it.volume }.take(20).map { it.change }.toList().average().takeIf { it.isFinite() }
    val fxChange = listOfNotNull(macro.usdChange, macro.eurChange).average().takeIf { it.isFinite() }
    val metalChange = listOfNotNull(macro.goldChange, macro.silverChange, macro.copperChange).average().takeIf { it.isFinite() }
    val changes = linkedMapOf("COIN" to cryptoChange, "DÖVİZ" to fxChange, "MADEN" to metalChange)
    val valid = changes.filterValues { it != null }
    if (valid.size < 2) return "Piyasa verisi eksik • rotasyon yapılmadı. Coin ${cryptoChange?.let { "%.2f%%".format(Locale.US, it) } ?: "—"}, Döviz ${fxChange?.let { "%.2f%%".format(Locale.US, it) } ?: "—"}, Maden ${metalChange?.let { "%.2f%%".format(Locale.US, it) } ?: "—"}."

    val total = prefs.getFloat("bg_initial_cash", 10000f).toDouble().coerceAtLeast(1.0)
    val editor = prefs.edit()
    var coinPct = prefs.getFloat("ttps_crypto_pct", 50f).toDouble().coerceIn(20.0, 60.0)
    var fxPct = prefs.getFloat("ttps_fx_pct", 25f).toDouble().coerceIn(10.0, 40.0)
    var metalPct = prefs.getFloat("ttps_metals_pct", 25f).toDouble().coerceIn(10.0, 40.0)
    val current = prefs.getString("ttps_current_market", "COIN") ?: "COIN"
    val best = valid.maxByOrNull { it.value ?: Double.NEGATIVE_INFINITY }
    val currentChange = changes[current]
    val bestChange = best?.value
    val now = System.currentTimeMillis()
    val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
    val storedDay = prefs.getString("ttps_rotation_day", "") ?: ""
    var dailyCount = if (storedDay == day) prefs.getInt("ttps_rotations_today", 0) else 0
    val lastRotation = prefs.getLong("ttps_last_rotation", 0L)
    val currentScore = currentChange?.let { (50.0 + it * 5.0).coerceIn(0.0, 100.0) }
    val bestScore = bestChange?.let { (50.0 + it * 5.0).coerceIn(0.0, 100.0) }
    var decision = "Rotasyon yapılmadı"

    // The current version uses a transparent momentum proxy; a 15-point gap means 3 percentage points.
    if (best != null && best.key != current && currentScore != null && bestScore != null &&
        bestScore - currentScore >= 15.0 && dailyCount < 2 && now - lastRotation >= 60 * 60 * 1000L) {
        val sourcePct = when (current) { "COIN" -> coinPct; "DÖVİZ" -> fxPct; else -> metalPct }
        val targetPct = when (best.key) { "COIN" -> coinPct; "DÖVİZ" -> fxPct; else -> metalPct }
        val minSource = if (current == "COIN") 20.0 else 10.0
        val maxTarget = if (best.key == "COIN") 60.0 else 40.0
        val moved = minOf(10.0, (sourcePct - minSource).coerceAtLeast(0.0), (maxTarget - targetPct).coerceAtLeast(0.0))
        if (moved > 0.0) {
            when (current) { "COIN" -> coinPct -= moved; "DÖVİZ" -> fxPct -= moved; else -> metalPct -= moved }
            when (best.key) { "COIN" -> coinPct += moved; "DÖVİZ" -> fxPct += moved; else -> metalPct += moved }
            dailyCount++
            editor.putLong("ttps_last_rotation", now).putInt("ttps_rotations_today", dailyCount)
                .putString("ttps_rotation_day", day).putString("ttps_current_market", best.key)
            decision = "$current → ${best.key}: ${"%.1f".format(Locale.US, moved)} yüzde puan sanal pay aktarımı"
            val log = runCatching { JSONArray(prefs.getString("ttps_rotation_history", "[]") ?: "[]") }.getOrElse { JSONArray() }
            log.put(JSONObject().put("time", now).put("from", current).put("to", best.key)
                .put("percentage", moved).put("amount", total * moved / 100.0)
                .put("reason", "Momentum puanı farkı ≥ 15; sanal pay defteri"))
            while (log.length() > 100) log.remove(0)
            editor.putString("ttps_rotation_history", log.toString())
        } else decision = "Kaynak/hedef pay sınırı nedeniyle aktarım yapılmadı"
    } else if (dailyCount >= 2) decision = "Günlük en fazla 2 rotasyon sınırına ulaşıldı"
    else if (now - lastRotation < 60 * 60 * 1000L) decision = "Rotasyon bekleme süresi devam ediyor (60 dakika)"
    else if (bestScore != null && currentScore != null && bestScore - currentScore < 15.0) decision = "Fırsat farkı 15 puanın altında"

    editor.putFloat("ttps_crypto_pct", coinPct.toFloat()).putFloat("ttps_fx_pct", fxPct.toFloat())
        .putFloat("ttps_metals_pct", metalPct.toFloat()).putLong("ttps_last_scan", now)
        .putString("ttps_rotation_day", day).putInt("ttps_rotations_today", dailyCount).apply()
    val dataLine = changes.entries.joinToString(" • ") { (name, change) ->
        "$name ${change?.let { "${if (it >= 0) "+" else ""}${"%.2f".format(Locale.US, it)}%" } ?: "veri yok"}"
    }
    return "$dataLine. $decision. Sanal paylar: Coin %${"%.1f".format(Locale.US, coinPct)}, Döviz %${"%.1f".format(Locale.US, fxPct)}, Maden %${"%.1f".format(Locale.US, metalPct)}. Gerçek emir/transfer yok."
}
