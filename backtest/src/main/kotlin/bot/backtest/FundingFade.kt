package bot.backtest

import bot.model.Candle

/**
 * Против толпы по funding. Funding выше +threshold (лонги переплачивают) -> шорт; ниже -threshold -> лонг.
 * Выход, когда |funding| падает ниже половины порога. Стратегия видит funding, известный на момент закрытия свечи.
 * Сам funding в P&L бэктеста не учитывается: для входа против перекоса это консервативно (по такой позиции funding получают).
 */
class FundingFade(
    private val derivs: DerivData,
    private val barMillis: Long,
    private val threshold: Double,
    private val stopPct: Double? = null,
    private val takePct: Double? = null,
) : Strategy {
    override val name: String = "Funding-откат(порог ${"%.3f".format(java.util.Locale.US, threshold * 100)}%)"

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        val closeTime = history.last().openTime + barMillis
        val f = derivs.fundingAt(closeTime) ?: return Action.Hold
        if (position != null && kotlin.math.abs(f) < threshold / 2) return Action.Exit
        return when {
            f >= threshold -> Action.Enter(Side.SHORT, stopPct, takePct)
            f <= -threshold -> Action.Enter(Side.LONG, stopPct, takePct)
            else -> Action.Hold
        }
    }
}
