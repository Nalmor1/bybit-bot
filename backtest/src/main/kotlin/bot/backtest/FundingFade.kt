package bot.backtest

import bot.model.Candle

/**
 * Против толпы по funding. Funding выше +threshold (лонги переплачивают) -> шорт; ниже -threshold -> лонг.
 * Выход, когда |funding| падает ниже половины порога. Стратегия видит funding, известный до момента закрытия свечи.
 * Стратегия только создаёт сигналы; фактический funding P&L учитывает Backtester, если CostModel.funding задан.
 */
class FundingFade(
    private val derivs: DerivData,
    private val barMillis: Long,
    private val threshold: Double,
    private val stopPct: Double? = null,
    private val takePct: Double? = null,
) : Strategy {
    init {
        require(barMillis > 0L) { "barMillis должен быть положительным" }
        require(threshold.isFinite() && threshold > 0.0) { "threshold должен быть конечным и положительным" }
        validateProtectivePercents(stopPct, takePct)
    }

    override val name: String = "Funding-откат(порог ${"%.3f".format(java.util.Locale.US, threshold * 100)}%)"

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        val closeTime = history.last().openTime + barMillis
        // A funding point stamped exactly at candle close may settle after the strategy's decision point.
        val f = derivs.fundingAt(closeTime - 1L) ?: return Action.Hold
        if (position != null && kotlin.math.abs(f) < threshold / 2) return Action.Exit
        return when {
            f >= threshold -> Action.Enter(Side.SHORT, stopPct, takePct)
            f <= -threshold -> Action.Enter(Side.LONG, stopPct, takePct)
            else -> Action.Hold
        }
    }
}
