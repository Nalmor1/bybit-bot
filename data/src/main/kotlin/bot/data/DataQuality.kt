package bot.data

import bot.model.Candle
import bot.model.Interval

data class Gap(val fromOpenTime: Long, val toOpenTime: Long, val missingCandles: Long)

data class QualityReport(
    val count: Int,
    val firstOpenTime: Long?,
    val lastOpenTime: Long?,
    val gaps: List<Gap>,
    val duplicates: Int,
    val badCandles: Int,
) {
    val ok: Boolean get() = gaps.isEmpty() && duplicates == 0 && badCandles == 0
}

object DataQuality {
    fun check(candles: List<Candle>, interval: Interval): QualityReport {
        val gaps = ArrayList<Gap>()
        var duplicates = 0
        var bad = 0
        for (i in candles.indices) {
            val c = candles[i]
            val invalid = c.open <= 0 || c.high <= 0 || c.low <= 0 || c.close <= 0 ||
                c.high < c.low || c.open > c.high || c.open < c.low ||
                c.close > c.high || c.close < c.low || c.volume < 0
            if (invalid) bad++
            if (i > 0) {
                val diff = c.openTime - candles[i - 1].openTime
                when {
                    diff == 0L -> duplicates++
                    diff > interval.millis ->
                        gaps.add(Gap(candles[i - 1].openTime, c.openTime, diff / interval.millis - 1))
                }
            }
        }
        return QualityReport(
            count = candles.size,
            firstOpenTime = candles.firstOrNull()?.openTime,
            lastOpenTime = candles.lastOrNull()?.openTime,
            gaps = gaps,
            duplicates = duplicates,
            badCandles = bad,
        )
    }
}
