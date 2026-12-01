package bot.backtest

import bot.model.Candle

class Candidate(val label: String, val create: () -> Strategy)

data class WfWindow(
    val trainFrom: Long,
    val testFrom: Long,
    val testTo: Long,
    val bestLabel: String?,
    val trainStats: Stats,
    val testStats: Stats,
)

data class WfResult(
    val windows: List<WfWindow>,
    val oosTrades: List<Trade>,
    val haltedByRisk: Boolean = false,
)

/** Rolling walk-forward selection. OOS warmup updates indicators but cannot execute pre-test trades. */
object WalkForward {
    fun run(
        candles: List<Candle>,
        barMillis: Long,
        candidates: List<Candidate>,
        trainMs: Long,
        testMs: Long,
        warmupBars: Int,
        costs: CostModel,
        standAsideIfLosing: Boolean = true,
        minTrainTrades: Int = 3,
        maxTrainingDrawdown: Double = 0.15,
        maxOosDrawdown: Double = 0.15,
    ): WfResult {
        require(barMillis > 0L) { "barMillis должен быть положительным" }
        require(trainMs > 0L) { "trainMs должен быть положительным" }
        require(testMs > 0L) { "testMs должен быть положительным" }
        require(warmupBars >= 0) { "warmupBars не может быть отрицательным" }
        require(minTrainTrades > 0) { "minTrainTrades должен быть положительным" }
        require(maxTrainingDrawdown.isFinite() && maxTrainingDrawdown in 0.0..1.0) {
            "maxTrainingDrawdown должен быть в диапазоне [0, 1]"
        }
        require(maxOosDrawdown.isFinite() && maxOosDrawdown in 0.0..1.0) {
            "maxOosDrawdown должен быть в диапазоне [0, 1]"
        }
        require(candidates.isNotEmpty()) { "нет вариантов параметров" }
        if (candles.isEmpty()) return WfResult(emptyList(), emptyList())
        require(candles.zipWithNext().all { (a, b) -> b.openTime > a.openTime }) {
            "свечи должны быть строго отсортированы по openTime без дубликатов"
        }

        val windows = ArrayList<WfWindow>()
        val oos = ArrayList<Trade>()
        val first = candles.first().openTime
        val last = candles.last().openTime + barMillis
        var trainFrom = first
        var oosEquity = 1.0
        var oosPeak = 1.0
        var haltedByRisk = false

        while (trainFrom + trainMs + testMs <= last) {
            val testFrom = trainFrom + trainMs
            val testTo = testFrom + testMs
            // Give indicators pre-training history, but exclude warmup-period trades from model selection.
            val trainStart = lowerBound(candles, trainFrom)
            val trainWarmupStart = maxOf(0, trainStart - warmupBars)
            val trainSlice = candles.subList(trainWarmupStart, lowerBound(candles, testFrom))

            var best: Candidate? = null
            var bestStats: Stats? = null
            for (cand in candidates) {
                val st = StatsCalc.of(Backtester.run(trainSlice, cand.create(), costs, tradeFrom = trainFrom + barMillis, barMillis = barMillis))
                // A tiny training sample is too easy to select by chance; require a minimum trade count.
                if (st.trades >= minTrainTrades &&
                    st.compoundedDrawdown <= maxTrainingDrawdown &&
                    (bestStats == null || st.netSum > bestStats.netSum)
                ) {
                    best = cand
                    bestStats = st
                }
            }
            val trainStats = bestStats ?: StatsCalc.of(emptyList())
            val testTrades =
                if (best == null || haltedByRisk || (standAsideIfLosing && trainStats.netSum <= 0.0)) emptyList()
                else {
                    val from = maxOf(0, lowerBound(candles, testFrom) - warmupBars)
                    val slice = candles.subList(from, lowerBound(candles, testTo))
                    Backtester.run(slice, best.create(), costs, tradeFrom = testFrom, barMillis = barMillis)
                }

            // Enforce a portfolio-level OOS drawdown stop across all rolling test windows.
            // Keep the trade that breaches the limit, then stand aside for all later windows.
            val acceptedTrades = ArrayList<Trade>()
            for (trade in testTrades) {
                acceptedTrades.add(trade)
                val fraction = trade.capitalFraction.coerceIn(0.0, 1.0)
                val favorableEquity = oosEquity * (1.0 + fraction * trade.maxFavorableExcursion)
                if (favorableEquity > oosPeak) oosPeak = favorableEquity
                val adverseLoss = trade.maxAdverseExcursion + trade.fees + trade.funding.coerceAtLeast(0.0)
                val adverseEquity = oosEquity * (1.0 - fraction * adverseLoss)
                val adverseDrawdown = 1.0 - adverseEquity / oosPeak
                oosEquity *= (1.0 + fraction * trade.net).coerceAtLeast(0.0)
                val realizedDrawdown = 1.0 - oosEquity / oosPeak
                if (oosEquity > oosPeak) oosPeak = oosEquity
                if (maxOf(adverseDrawdown, realizedDrawdown) >= maxOosDrawdown) {
                    haltedByRisk = true
                    break
                }
            }

            oos.addAll(acceptedTrades)
            val traded = acceptedTrades.isNotEmpty()
            windows.add(WfWindow(trainFrom, testFrom, testTo, if (traded) best?.label else null, trainStats, StatsCalc.of(acceptedTrades)))
            trainFrom += testMs
        }
        return WfResult(windows, oos, haltedByRisk)
    }

    /** Index of first candle with openTime >= t. */
    private fun lowerBound(candles: List<Candle>, t: Long): Int {
        var lo = 0
        var hi = candles.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (candles[mid].openTime < t) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
