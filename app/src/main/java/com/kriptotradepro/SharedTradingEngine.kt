package com.kriptotradepro

/** Shared order/risk gate used by every strategy and market bot. */
enum class TradingMode { VIRTUAL, REAL }

enum class BotStrategy { TREND, FAST_TRADING, PULLBACK, PROTECTION }

data class TradeRiskRequest(
    val mode: TradingMode,
    val availableCash: Double,
    val equity: Double,
    val remainingAllocation: Double,
    val userTradeLimit: Double,
    val requestedAmount: Double,
    val openPositions: Int,
    val maxOpenPositions: Int,
    val dailyLossPercent: Double = 0.0,
    val maxDailyLossPercent: Double = 5.0,
    val marketDataAgeMillis: Long = 0L,
    val maxMarketDataAgeMillis: Long = 60_000L,
    val emergencyStop: Boolean = false,
    val minimumOrder: Double = 1.0
)

data class TradeRiskDecision(
    val allowed: Boolean,
    val approvedAmount: Double = 0.0,
    val reason: String
)

/**
 * Single risk gate. REAL mode is deliberately blocked until a verified server-side
 * exchange adapter is deployed and explicitly enabled; this Android build cannot
 * accidentally turn a virtual signal into a real exchange order.
 */
object SharedTradingEngine {
    fun evaluate(request: TradeRiskRequest): TradeRiskDecision {
        if (request.emergencyStop) return TradeRiskDecision(false, reason = "ACİL DURDURMA etkin")
        if (request.mode == TradingMode.REAL) return TradeRiskDecision(false, reason = "Gerçek Paribu emir bağlantısı henüz doğrulanmadı")
        if (request.marketDataAgeMillis > request.maxMarketDataAgeMillis) return TradeRiskDecision(false, reason = "Piyasa verisi güncel değil")
        if (request.dailyLossPercent <= -kotlin.math.abs(request.maxDailyLossPercent)) return TradeRiskDecision(false, reason = "Günlük zarar sınırına ulaşıldı")
        if (request.maxOpenPositions <= 0 || request.openPositions >= request.maxOpenPositions) return TradeRiskDecision(false, reason = "Açık pozisyon sınırı dolu")
        if (request.userTradeLimit <= 0.0) return TradeRiskDecision(false, reason = "İşlem başı limit belirlenmedi")
        if (request.availableCash <= 0.0 || request.equity <= 0.0 || request.remainingAllocation <= 0.0) {
            return TradeRiskDecision(false, reason = "Kullanılabilir sanal bütçe yok")
        }
        val equityCap = request.equity * 0.02
        val approved = minOf(
            request.requestedAmount.coerceAtLeast(0.0),
            request.availableCash,
            request.remainingAllocation,
            request.userTradeLimit,
            equityCap
        )
        if (!approved.isFinite() || approved < request.minimumOrder) {
            return TradeRiskDecision(false, reason = "Risk sınırları içinde yeterli işlem tutarı yok")
        }
        return TradeRiskDecision(true, approved, "İşlem risk sınırlarından geçti")
    }

    fun modeFromPreference(value: String?): TradingMode =
        if (value.equals("REAL", ignoreCase = true)) TradingMode.REAL else TradingMode.VIRTUAL
}
