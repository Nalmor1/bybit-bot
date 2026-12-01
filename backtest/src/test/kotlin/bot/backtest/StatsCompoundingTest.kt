package bot.backtest

import kotlin.test.Test
import kotlin.test.assertEquals

class StatsCompoundingTest {
    @Test
    fun compoundedReturnAndRealizedEquityDrawdownAreCalculatedSeparatelyFromAdditivePnl() {
        val trades = listOf(
            Trade(Side.LONG, 0, 1, 100.0, 110.0, 0.10, 0.0, 0.10, ExitReason.SIGNAL),
            Trade(Side.LONG, 2, 3, 100.0, 90.0, -0.10, 0.0, -0.10, ExitReason.SIGNAL)
        )

        val stats = StatsCalc.of(trades)

        assertEquals(0.0, stats.netSum, 1e-12)
        assertEquals(-0.01, stats.compoundedReturn, 1e-12)
        assertEquals(1.0 - 0.99 / 1.10, stats.compoundedDrawdown, 1e-12)
    }

    @Test
    fun riskSizedTradeUsesOnlyConfiguredCapitalFraction() {
        val trade = Trade(
            Side.LONG, 0, 1, 100.0, 90.0, -0.10, 0.0, -0.10,
            ExitReason.STOP, capitalFraction = 0.05, maxAdverseExcursion = 0.10
        )
        val stats = StatsCalc.of(listOf(trade))
        assertEquals(-0.005, stats.compoundedReturn, 1e-12)
        assertEquals(0.005, stats.compoundedDrawdown, 1e-12)
    }

    @Test
    fun aTotalLossCannotCreateNegativeCompoundedEquity() {
        val trades = listOf(
            Trade(Side.SHORT, 0, 1, 100.0, 250.0, -1.50, 0.0, -1.50, ExitReason.SIGNAL)
        )

        val stats = StatsCalc.of(trades)

        assertEquals(-1.0, stats.compoundedReturn, 1e-12)
        assertEquals(1.0, stats.compoundedDrawdown, 1e-12)
    }
}
