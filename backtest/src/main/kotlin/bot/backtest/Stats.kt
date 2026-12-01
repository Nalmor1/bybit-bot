package bot.backtest

/** Trade-level metrics plus account-equity simulation using each trade's risk-sized capital fraction. */
data class Stats(
    val trades: Int,
    val winRate: Double,
    val grossSum: Double,
    val feeSum: Double,
    val netSum: Double,
    val avgNet: Double,
    val profitFactor: Double,
    /** Peak-to-trough drawdown of cumulative risk-weighted additive PnL. */
    val maxDrawdown: Double,
    val fundingSum: Double = 0.0,
    /** Compounded account return using risk-sized positions; assumes one position at a time. */
    val compoundedReturn: Double = 0.0,
    /** Peak-to-trough drawdown on risk-sized equity at closed-trade marks; intratrade path is not inferred from unordered MAE/MFE. */
    val compoundedDrawdown: Double = 0.0,
)

object StatsCalc {
    fun of(trades: List<Trade>): Stats {
        if (trades.isEmpty()) return Stats(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val wins = trades.filter { it.net > 0 }
        val winSum = wins.sumOf { it.net * it.capitalFraction }
        val lossSum = -trades.filter { it.net <= 0 }.sumOf { it.net * it.capitalFraction }
        var cum = 0.0
        var peak = 0.0
        var maxDd = 0.0
        var equity = 1.0
        var equityPeak = 1.0
        var equityMaxDd = 0.0
        for (t in trades) {
            val weightedNet = t.net * t.capitalFraction
            cum += weightedNet
            if (cum > peak) peak = cum
            if (peak - cum > maxDd) maxDd = peak - cum

            // Reinvest the full current equity into each sequential trade. A loss of >=100%
            // wipes the simulated account; negative equity is not allowed to compound.
            val fraction = t.capitalFraction.coerceIn(0.0, 1.0)
            // Conservatively assume the best favorable excursion happened before the worst adverse one.
            val favorableEquity = equity * (1.0 + fraction * t.maxFavorableExcursion)
            if (favorableEquity > equityPeak) equityPeak = favorableEquity
            val adverseLoss = t.maxAdverseExcursion + t.fees + t.funding.coerceAtLeast(0.0)
            val adverseEquity = equity * (1.0 - fraction * adverseLoss)
            if (equityPeak > 0.0) {
                val adverseDd = 1.0 - adverseEquity / equityPeak
                if (adverseDd > equityMaxDd) equityMaxDd = adverseDd
            }
            equity *= (1.0 + fraction * t.net).coerceAtLeast(0.0)
            if (equity > equityPeak) equityPeak = equity
            if (equityPeak > 0.0) {
                val dd = 1.0 - equity / equityPeak
                if (dd > equityMaxDd) equityMaxDd = dd
            }
        }
        return Stats(
            trades = trades.size,
            winRate = wins.size.toDouble() / trades.size,
            grossSum = trades.sumOf { it.gross * it.capitalFraction },
            feeSum = trades.sumOf { it.fees * it.capitalFraction },
            netSum = trades.sumOf { it.net * it.capitalFraction },
            avgNet = trades.sumOf { it.net * it.capitalFraction } / trades.size,
            profitFactor = if (lossSum > 0) winSum / lossSum else if (winSum > 0) Double.POSITIVE_INFINITY else 0.0,
            maxDrawdown = maxDd,
            fundingSum = trades.sumOf { it.funding * it.capitalFraction },
            compoundedReturn = equity - 1.0,
            compoundedDrawdown = equityMaxDd,
        )
    }
}
