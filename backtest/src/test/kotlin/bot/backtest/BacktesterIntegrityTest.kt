package bot.backtest

import bot.model.Candle
import bot.model.TimedValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BacktesterIntegrityTest {
    private fun candle(t: Long, open: Double = 100.0, high: Double = 101.0, low: Double = 99.0, close: Double = 100.0) =
        Candle(t, open, high, low, close, 1.0, 100.0)

    @Test
    fun warmupNeverOpensPositionBeforeOosBoundary() {
        val bars = listOf(candle(0), candle(60_000), candle(120_000), candle(180_000))
        val strategy = object : Strategy {
            override val name = "always-long"
            override fun onCandle(history: List<Candle>, position: Position?) = Action.Enter(Side.LONG)
        }
        val trades = Backtester.run(bars, strategy, tradeFrom = 120_000, barMillis = 60_000)
        assertEquals(1, trades.size)
        assertEquals(120_000L, trades.single().entryTime)
        assertEquals(240_000L, trades.single().exitTime)
    }

    @Test
    fun endCloseUsesEndOfLastCandleAndIncludesFundingAtThatTime() {
        val bars = listOf(candle(0), candle(60_000))
        val funding = DerivData(listOf(TimedValue(120_000, 0.001)), emptyList())
        val strategy = object : Strategy {
            override val name = "enter-on-first"
            override fun onCandle(history: List<Candle>, position: Position?): Action =
                if (history.size == 1) Action.Enter(Side.LONG) else Action.Hold
        }
        val trade = Backtester.run(bars, strategy, CostModel(takerFee = 0.0, slippage = 0.0, funding = funding), barMillis = 60_000).single()
        assertEquals(120_000L, trade.exitTime)
        assertEquals(0.001, trade.funding, 1e-12)
        assertEquals(-0.001, trade.net, 1e-12)
    }

    @Test
    fun stopWinsWhenStopAndTakeAreBothTouched() {
        val bars = listOf(
            candle(0),
            candle(60_000, open = 100.0, high = 105.0, low = 95.0, close = 100.0),
        )
        val strategy = object : Strategy {
            override val name = "bracket"
            override fun onCandle(history: List<Candle>, position: Position?) =
                if (history.size == 1) Action.Enter(Side.LONG, stopPct = 0.02, takePct = 0.02) else Action.Hold
        }
        val trade = Backtester.run(bars, strategy, CostModel(takerFee = 0.0, slippage = 0.0), barMillis = 60_000).single()
        assertEquals(ExitReason.STOP, trade.reason)
        assertTrue(trade.net < 0.0)
    }

    @Test
    fun unprotectedEntriesReceiveDefaultStopAndRiskBasedPositionSizing() {
        // Keep this test focused on the default stop and risk-based sizing:
        // the candle has no favourable excursion before reaching the stop.
        val bars = listOf(
            candle(0),
            candle(60_000, open = 100.0, high = 100.0, low = 97.9, close = 99.0)
        )
        val strategy = object : Strategy {
            override val name = "unprotected-entry"
            override fun onCandle(history: List<Candle>, position: Position?) =
                if (history.size == 1) Action.Enter(Side.LONG) else Action.Hold
        }
        val trade = Backtester.run(
            bars, strategy, CostModel(takerFee = 0.0, slippage = 0.0), barMillis = 60_000
        ).single()
        assertEquals(ExitReason.STOP, trade.reason)
        assertEquals(0.02, trade.maxAdverseExcursion, 1e-12)
        assertEquals(0.125, trade.capitalFraction, 1e-12)
        val stats = StatsCalc.of(listOf(trade))
        assertEquals(-0.0025, stats.compoundedReturn, 1e-12)
        assertEquals(0.0025, stats.compoundedDrawdown, 1e-12)
    }

    @Test
    fun compoundedDrawdownIncludesFavourablePeakBeforeAdverseStopWithinCandle() {
        val bars = listOf(
            candle(0),
            candle(60_000, open = 100.0, high = 101.0, low = 97.9, close = 99.0)
        )
        val strategy = object : Strategy {
            override val name = "intrabar-excursion"
            override fun onCandle(history: List<Candle>, position: Position?) =
                if (history.size == 1) Action.Enter(Side.LONG) else Action.Hold
        }
        val trade = Backtester.run(
            bars, strategy, CostModel(takerFee = 0.0, slippage = 0.0), barMillis = 60_000
        ).single()
        val stats = StatsCalc.of(listOf(trade))

        assertEquals(0.01, trade.maxFavorableExcursion, 1e-12)
        assertEquals(0.02, trade.maxAdverseExcursion, 1e-12)
        assertEquals(0.125, trade.capitalFraction, 1e-12)
        assertEquals(-0.0025, stats.compoundedReturn, 1e-12)
        // Peak equity is 1 + 0.125 * 1%; trough equity is 1 - 0.125 * 2%.
        assertEquals(1.0 - 0.9975 / 1.00125, stats.compoundedDrawdown, 1e-12)
        assertTrue(stats.compoundedDrawdown > -stats.compoundedReturn)
    }

    @Test
    fun walkForwardRejectsCandidateWhoseTrainingDrawdownExceedsLimit() {
        val bars = (0..160).map { i ->
            candle(i * 60_000L, open = 100.0, high = 101.0, low = 97.9, close = 100.0)
        }
        val candidate = Candidate("always-stop") {
            object : Strategy {
                override val name = "always-stop"
                override fun onCandle(history: List<Candle>, position: Position?) =
                    if (position == null) Action.Enter(Side.LONG) else Action.Hold
            }
        }
        val result = WalkForward.run(
            candles = bars,
            barMillis = 60_000,
            candidates = listOf(candidate),
            trainMs = 150 * 60_000L,
            testMs = 10 * 60_000L,
            warmupBars = 0,
            costs = CostModel(takerFee = 0.0, slippage = 0.0),
            minTrainTrades = 3,
            maxTrainingDrawdown = 0.15
        )
        assertEquals(1, result.windows.size)
        assertEquals(null, result.windows.single().bestLabel)
        assertTrue(result.windows.single().trainStats.trades == 0)
        assertTrue(result.oosTrades.isEmpty())
    }

    @Test
    fun walkForwardStopsFutureWindowsAfterOosDrawdownLimitIsReached() {
        val bars = (0..44).map { i ->
            candle(i * 60_000L, open = 100.0, high = 101.0, low = 97.9, close = 100.0)
        }
        val candidate = Candidate("always-stop") {
            object : Strategy {
                override val name = "always-stop"
                override fun onCandle(history: List<Candle>, position: Position?) =
                    if (position == null) Action.Enter(Side.LONG) else Action.Hold
            }
        }
        val result = WalkForward.run(
            candles = bars,
            barMillis = 60_000,
            candidates = listOf(candidate),
            trainMs = 4 * 60_000L,
            testMs = 20 * 60_000L,
            warmupBars = 0,
            costs = CostModel(takerFee = 0.0, slippage = 0.0),
            standAsideIfLosing = false,
            minTrainTrades = 1,
            maxTrainingDrawdown = 1.0,
            maxOosDrawdown = 0.004
        )
        assertTrue(result.haltedByRisk)
        assertEquals(2, result.oosTrades.size)
        assertEquals(0, result.windows.last().testStats.trades)
    }

    @Test
    fun oosDrawdownBreakerStopsAfterGapThroughStopButCannotCapGapLoss() {
        val bars = (0..44).map { i ->
            if (i == 5) candle(i * 60_000L, open = 80.0, high = 80.0, low = 80.0, close = 80.0)
            else candle(i * 60_000L)
        }
        val candidate = Candidate("always-long") {
            object : Strategy {
                override val name = "always-long"
                override fun onCandle(history: List<Candle>, position: Position?) =
                    if (position == null) Action.Enter(Side.LONG) else Action.Hold
            }
        }
        val threshold = 0.004
        val result = WalkForward.run(
            candles = bars,
            barMillis = 60_000,
            candidates = listOf(candidate),
            trainMs = 4 * 60_000L,
            testMs = 20 * 60_000L,
            warmupBars = 0,
            costs = CostModel(takerFee = 0.0, slippage = 0.0),
            standAsideIfLosing = false,
            minTrainTrades = 1,
            maxTrainingDrawdown = 1.0,
            maxOosDrawdown = threshold
        )

        assertTrue(result.haltedByRisk)
        assertEquals(1, result.oosTrades.size)
        val gapTrade = result.oosTrades.single()
        assertEquals(ExitReason.STOP, gapTrade.reason)
        assertEquals(80.0, gapTrade.exitPrice, 1e-12)
        assertEquals(0.20, gapTrade.maxAdverseExcursion, 1e-12)
        // The breaker halts subsequent trading, but a stop cannot cap a gap-through loss.
        assertTrue(StatsCalc.of(result.oosTrades).compoundedDrawdown > threshold)
        assertTrue(result.windows.drop(1).all { it.testStats.trades == 0 })
    }

    @Test
    fun derivativeSeriesMustBeSortedFiniteAndUnique() {
        assertFailsWith<IllegalArgumentException> {
            DerivData(listOf(TimedValue(2, 0.1), TimedValue(1, 0.2)), emptyList())
        }
        assertFailsWith<IllegalArgumentException> {
            DerivData(listOf(TimedValue(1, Double.NaN)), emptyList())
        }
    }

    @Test
    fun fundingLookupDoesNotSeeFutureObservation() {
        val d = DerivData(listOf(TimedValue(100, 0.01), TimedValue(200, 0.02)), emptyList())
        assertEquals(0.01, d.fundingAt(199))
        assertEquals(0.02, d.fundingAt(200))
        assertEquals(0.01, d.fundingSum(99, 200, false), 1e-12)
        assertEquals(0.03, d.fundingSum(99, 200, true), 1e-12)
    }
    @Test
    fun walkForwardWarmupCannotCreatePreTestTradeOrCarryPositionIntoOos() {
        val bars = listOf(
            candle(0), candle(60_000), candle(120_000),
            candle(180_000), candle(240_000)
        )
        val candidate = Candidate("always-long") {
            object : Strategy {
                override val name = "always-long"
                override fun onCandle(history: List<Candle>, position: Position?) =
                    if (position == null) Action.Enter(Side.LONG) else Action.Hold
            }
        }
        val result = WalkForward.run(
            candles = bars,
            barMillis = 60_000,
            candidates = listOf(candidate),
            trainMs = 120_000,
            testMs = 120_000,
            warmupBars = 2,
            costs = CostModel(takerFee = 0.0, slippage = 0.0),
            standAsideIfLosing = false,
            minTrainTrades = 1
        )
        assertEquals(1, result.oosTrades.size)
        assertEquals(120_000L, result.oosTrades.single().entryTime)
        assertEquals(240_000L, result.oosTrades.single().exitTime)
    }


    @Test
    fun walkForwardTrainingDoesNotExecuteSignalFromBeforeTrainingWindow() {
        val bars = listOf(
            candle(0), candle(60_000), candle(120_000),
            candle(180_000), candle(240_000), candle(300_000),
            candle(360_000), candle(420_000)
        )
        val candidate = Candidate("pre-training-only-signal") {
            object : Strategy {
                override val name = "pre-training-only-signal"
                override fun onCandle(history: List<Candle>, position: Position?) =
                    if (history.last().openTime < 120_000L) Action.Enter(Side.LONG) else Action.Hold
            }
        }
        val result = WalkForward.run(
            candles = bars,
            barMillis = 60_000,
            candidates = listOf(candidate),
            trainMs = 120_000,
            testMs = 120_000,
            warmupBars = 2,
            costs = CostModel(takerFee = 0.0, slippage = 0.0),
            standAsideIfLosing = false,
            minTrainTrades = 1
        )
        val secondWindow = result.windows[1]
        assertEquals(120_000L, secondWindow.trainFrom)
        assertEquals(0, secondWindow.trainStats.trades)
    }


    @Test
    fun shortPositionReceivesPositiveFundingWhenRateIsPositive() {
        val bars = listOf(candle(0), candle(60_000), candle(120_000))
        val funding = DerivData(listOf(TimedValue(120_000, 0.001)), emptyList())
        val strategy = object : Strategy {
            override val name = "short-on-first"
            override fun onCandle(history: List<Candle>, position: Position?) =
                if (history.size == 1) Action.Enter(Side.SHORT) else Action.Hold
        }
        val trade = Backtester.run(
            bars, strategy,
            CostModel(takerFee = 0.0, slippage = 0.0, funding = funding),
            barMillis = 60_000
        ).single()
        assertEquals(-0.001, trade.funding, 1e-12)
        assertEquals(0.001, trade.net, 1e-12)
    }

    @Test
    fun signalExitAtFundingTimestampExcludesThatSettlement() {
        val bars = listOf(candle(0), candle(60_000), candle(120_000))
        val funding = DerivData(listOf(TimedValue(120_000, 0.001)), emptyList())
        val strategy = object : Strategy {
            override val name = "enter-then-exit"
            override fun onCandle(history: List<Candle>, position: Position?) =
                if (history.size == 1) Action.Enter(Side.LONG)
                else if (position != null) Action.Exit
                else Action.Hold
        }
        val trade = Backtester.run(
            bars, strategy,
            CostModel(takerFee = 0.0, slippage = 0.0, funding = funding),
            barMillis = 60_000
        ).single()
        assertEquals(ExitReason.SIGNAL, trade.reason)
        assertEquals(0.0, trade.funding, 1e-12)
    }

    @Test
    fun fundingStrategyDoesNotSeeSettlementAtCurrentCandleClose() {
        val history = listOf(candle(0, close = 100.0))
        val futureSettlement = DerivData(listOf(TimedValue(60_000, 0.001)), emptyList())
        val strategy = FundingFade(futureSettlement, 60_000, 0.0003)
        assertEquals(Action.Hold, strategy.onCandle(history, null))
    }

    @Test
    fun oiStrategyDoesNotSeeObservationAfterCurrentCandle() {
        val history = listOf(candle(0, close = 100.0), candle(60_000, close = 101.0))
        val oi = DerivData(
            emptyList(),
            listOf(TimedValue(0, 100.0), TimedValue(60_000, 100.0), TimedValue(120_000, 200.0))
        )
        val strategy = OiMomentum(oi, 60_000, n = 1, oiPct = 0.01)
        assertEquals(Action.Hold, strategy.onCandle(history, null))
    }

    @Test
    fun backtesterRejectsMissingBarDurationAndUnorderedCandles() {
        val strategy = object : Strategy {
            override val name = "hold"
            override fun onCandle(history: List<Candle>, position: Position?) = Action.Hold
        }
        assertFailsWith<IllegalArgumentException> {
            Backtester.run(listOf(candle(0)), strategy)
        }
        assertFailsWith<IllegalArgumentException> {
            Backtester.run(listOf(candle(60_000), candle(0)), strategy, barMillis = 60_000)
        }
        assertFailsWith<IllegalArgumentException> {
            Backtester.run(listOf(candle(0), candle(0)), strategy, barMillis = 60_000)
        }
    }

    @Test
    fun strategiesRejectInvalidParametersAtConstruction() {
        val empty = DerivData(emptyList(), emptyList())
        assertFailsWith<IllegalArgumentException> { Breakout(n = 20, stopPct = 1.0) }
        assertFailsWith<IllegalArgumentException> { EmaCross(fast = 5, slow = 20, takePct = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { BollingerRevert(n = 20, k = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { FundingFade(empty, barMillis = 0, threshold = 0.0003) }
        assertFailsWith<IllegalArgumentException> { FundingFade(empty, barMillis = 60_000, threshold = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { OiMomentum(empty, barMillis = 60_000, n = 0, oiPct = 0.01) }
        assertFailsWith<IllegalArgumentException> { OiMomentum(empty, barMillis = 60_000, n = 1, oiPct = Double.NaN) }
    }

    @Test
    fun rejectsInvalidCostsAndProtectiveOrderParameters() {
        assertFailsWith<IllegalArgumentException> { CostModel(takerFee = -0.001) }
        assertFailsWith<IllegalArgumentException> { CostModel(slippage = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { CostModel(takeProfitFee = 1.0) }
        assertFailsWith<IllegalArgumentException> { Action.Enter(Side.LONG, stopPct = 0.0) }
        assertFailsWith<IllegalArgumentException> { Action.Enter(Side.LONG, stopPct = 1.0) }
        assertFailsWith<IllegalArgumentException> { Action.Enter(Side.SHORT, takePct = Double.NaN) }
    }


    @Test
    fun walkForwardRejectsCandidateWithTooFewTrainingTrades() {
        val bars = listOf(candle(0), candle(60_000), candle(120_000), candle(180_000), candle(240_000))
        val candidate = Candidate("one-trade-only") {
            object : Strategy {
                override val name = "one-trade-only"
                override fun onCandle(history: List<Candle>, position: Position?) =
                    if (position == null) Action.Enter(Side.LONG) else Action.Hold
            }
        }
        val result = WalkForward.run(
            candles = bars,
            barMillis = 60_000,
            candidates = listOf(candidate),
            trainMs = 120_000,
            testMs = 120_000,
            warmupBars = 0,
            costs = CostModel(takerFee = 0.0, slippage = 0.0),
            standAsideIfLosing = false
        )
        assertEquals(1, result.windows.size)
        assertEquals(null, result.windows.single().bestLabel)
        assertEquals(0, result.windows.single().trainStats.trades)
        assertTrue(result.oosTrades.isEmpty())
    }

    @Test
    fun trendBreakoutRejectsLongBreakoutBelowEmaTrend() {
        val strategy = TrendBreakout(n = 2, fast = 2, slow = 3)
        val closes = listOf(20.0, 18.0, 16.0, 14.0, 15.0, 16.0)
        val history = closes.mapIndexed { i, close ->
            Candle(i * 60_000L, close, close, close, close, 1.0, close)
        }
        assertEquals(Action.Hold, strategy.onCandle(history, null))
    }

    @Test
    fun trendBreakoutRejectsInvalidEmaPeriods() {
        assertFailsWith<IllegalArgumentException> { TrendBreakout(n = 20, fast = 50, slow = 50) }
        assertFailsWith<IllegalArgumentException> { TrendBreakout(n = 1, fast = 5, slow = 20) }
    }

}
