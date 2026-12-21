package com.kriptotradepro

/** Initial user-approved limits for the tablet-local Paribu live-trading adapter. */
object RealTradingConfig {
    const val DEFAULT_PER_TRADE_LIMIT_TL = 10_000.0
    const val DEFAULT_DAILY_TRADE_LIMIT_TL = 100_000.0
    const val DEFAULT_RISK_PROFILE = "BALANCED"
    const val AUTO_TRADING_ENABLED_BY_DEFAULT = false

    fun perTradeLimit(prefs: android.content.SharedPreferences): Double =
        prefs.getFloat("real_trade_limit_tl", DEFAULT_PER_TRADE_LIMIT_TL.toFloat()).toDouble()

    fun dailyTradeLimit(prefs: android.content.SharedPreferences): Double =
        prefs.getFloat("real_daily_limit_tl", DEFAULT_DAILY_TRADE_LIMIT_TL.toFloat()).toDouble()

    fun riskProfile(prefs: android.content.SharedPreferences): String =
        prefs.getString("real_risk_profile", DEFAULT_RISK_PROFILE) ?: DEFAULT_RISK_PROFILE
}


/**
 * Bot-specific real-money limits approved for the first rollout. These limits are
 * deliberately separate from the manual Paribu screen's 10,000/100,000 TL limits.
 * Live bot execution remains disabled until order-fill reconciliation is implemented
 * and verified against Paribu's current API.
 */
object BotRealTradingConfig {
    const val PER_ORDER_CAP_TL = 100.0
    const val DAILY_TOTAL_CAP_TL = 100.0
    const val RISK_PROFILE = "BALANCED"
    const val LIVE_EXECUTION_ENABLED = false

    fun perOrderLimit(requested: Double): Double =
        if (requested.isFinite() && requested > 0.0) minOf(requested, PER_ORDER_CAP_TL) else 0.0

    fun remainingDailyLimit(usedToday: Double): Double =
        (DAILY_TOTAL_CAP_TL - usedToday.coerceAtLeast(0.0)).coerceAtLeast(0.0)

    fun validateOrder(amountTl: Double, usedTodayTl: Double, emergencyStop: Boolean): String? {
        if (emergencyStop) return "ACİL DURDURMA etkin"
        if (!LIVE_EXECUTION_ENABLED) return "Bot gerçek emir bağlantısı henüz etkinleştirilmedi"
        if (!amountTl.isFinite() || amountTl <= 0.0) return "Emir tutarı geçersiz"
        if (amountTl > PER_ORDER_CAP_TL) return "Emir başına 100 TL sınırı aşılamaz"
        if (amountTl > remainingDailyLimit(usedTodayTl)) return "Günlük 100 TL bot limiti doldu"
        return null
    }
}
