package bot.backtest

import bot.model.Candle

class Candidate(val label: String, val create: () -> Strategy)

data class WfWindow(
    val trainFrom: Long,
    val testFrom: Long,
    val testTo: Long,
    val bestLabel: String?, // null: на обучении все варианты в минусе, в тесте стоим в стороне
    val trainStats: Stats,
    val testStats: Stats,
)

data class WfResult(val windows: List<WfWindow>, val oosTrades: List<Trade>)

/**
 * Скользящая проверка: на окне обучения выбираем лучший вариант параметров (по чистому результату),
 * затем торгуем им на СЛЕДУЮЩЕМ окне, которое при выборе не использовалось. Окна сдвигаются на длину теста.
 * Перед тестом даём стратегии warmupBars свечей для прогрева индикаторов; сделки до начала теста не засчитываются.
 */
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
    ): WfResult {
        require(candidates.isNotEmpty()) { "нет вариантов параметров" }
        if (candles.isEmpty()) return WfResult(emptyList(), emptyList())
        val windows = ArrayList<WfWindow>()
        val oos = ArrayList<Trade>()
        val first = candles.first().openTime
        val last = candles.last().openTime + barMillis
        var trainFrom = first

        while (trainFrom + trainMs + testMs <= last) {
            val testFrom = trainFrom + trainMs
            val testTo = testFrom + testMs
            val trainSlice = candles.subList(lowerBound(candles, trainFrom), lowerBound(candles, testFrom))

            var best: Candidate? = null
            var bestStats: Stats? = null
            for (cand in candidates) {
                val st = StatsCalc.of(Backtester.run(trainSlice, cand.create(), costs))
                if (bestStats == null || st.netSum > bestStats.netSum) {
                    best = cand
                    bestStats = st
                }
            }
            val trainStats = bestStats ?: StatsCalc.of(emptyList())

            val testTrades: List<Trade> =
                if (best == null || (standAsideIfLosing && trainStats.netSum <= 0)) emptyList()
                else {
                    val from = maxOf(0, lowerBound(candles, testFrom) - warmupBars)
                    val slice = candles.subList(from, lowerBound(candles, testTo))
                    Backtester.run(slice, best.create(), costs).filter { it.entryTime >= testFrom }
                }
            oos.addAll(testTrades)
            val traded = best != null && !(standAsideIfLosing && trainStats.netSum <= 0)
            windows.add(WfWindow(trainFrom, testFrom, testTo, if (traded) best?.label else null, trainStats, StatsCalc.of(testTrades)))
            trainFrom += testMs
        }
        return WfResult(windows, oos)
    }

    /** Индекс первой свечи с openTime >= t. */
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
