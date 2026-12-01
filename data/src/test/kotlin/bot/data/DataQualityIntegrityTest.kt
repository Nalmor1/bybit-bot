package bot.data

import bot.model.Candle
import bot.model.Interval
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DataQualityIntegrityTest {
    private fun candle(t: Long, close: Double = 100.0) =
        Candle(t, 100.0, 101.0, 99.0, close, 1.0, 100.0)

    @Test
    fun detectsGapsAndOutOfOrderRows() {
        val report = DataQuality.check(
            listOf(candle(0), candle(60_000), candle(180_000), candle(120_000)),
            Interval.M1,
            now = 300_000
        )
        assertEquals(1, report.gaps.size)
        assertEquals(1, report.outOfOrder)
        assertFalse(report.ok)
    }

    @Test
    fun detectsUnalignedUnfinishedAndNonFiniteCandles() {
        val invalid = candle(30_000, Double.NaN)
        val unfinished = candle(240_000)
        val report = DataQuality.check(listOf(invalid, unfinished), Interval.M1, now = 250_000)
        assertEquals(1, report.unalignedTimestamps)
        assertEquals(1, report.badCandles)
        assertEquals(1, report.unfinishedCandles)
        assertFalse(report.ok)
    }
}
