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
    val outOfOrder: Int,
    val badCandles: Int,
    val unalignedTimestamps: Int,
    val unfinishedCandles: Int,
) {
    val ok: Boolean get() = gaps.isEmpty() && duplicates == 0 && outOfOrder == 0 &&
        badCandles == 0 && unalignedTimestamps == 0 && unfinishedCandles == 0
}

object DataQuality {
    fun check(candles: List<Candle>, interval: Interval, now: Long = System.currentTimeMillis()): QualityReport {
        val gaps = ArrayList<Gap>()
        var duplicates = 0
        var outOfOrder = 0
        var bad = 0
        var unaligned = 0
        var unfinished = 0
        for (i in candles.indices) {
            val c = candles[i]
            val invalid = !c.open.isFinite() || !c.high.isFinite() || !c.low.isFinite() ||
                !c.close.isFinite() || !c.volume.isFinite() || !c.turnover.isFinite() ||
                c.open <= 0.0 || c.high <= 0.0 || c.low <= 0.0 || c.close <= 0.0 ||
                c.high < c.low || c.open > c.high || c.open < c.low ||
                c.close > c.high || c.close < c.low || c.volume < 0.0 || c.turnover < 0.0
            if (invalid) bad++
            if (c.openTime < 0L || c.openTime % interval.millis != 0L) unaligned++
            if (c.openTime + interval.millis > now) unfinished++
            if (i > 0) {
                val previous = candles[i - 1].openTime
                when {
                    c.openTime == previous -> duplicates++
                    c.openTime < previous -> outOfOrder++
                    c.openTime - previous > interval.millis ->
                        gaps.add(Gap(previous, c.openTime, (c.openTime - previous) / interval.millis - 1))
                }
            }
        }
        return QualityReport(
            count = candles.size,
            firstOpenTime = candles.firstOrNull()?.openTime,
            lastOpenTime = candles.lastOrNull()?.openTime,
            gaps = gaps,
            duplicates = duplicates,
            outOfOrder = outOfOrder,
            badCandles = bad,
            unalignedTimestamps = unaligned,
            unfinishedCandles = unfinished,
        )
    }
}
