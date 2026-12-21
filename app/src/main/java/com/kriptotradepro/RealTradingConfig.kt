package com.kriptotradepro

/** Initial user-approved limits for the future server-side Paribu live-trading adapter. */
object RealTradingConfig {
    const val DEFAULT_PER_TRADE_LIMIT_TL = 9_999.0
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
