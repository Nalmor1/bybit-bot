package bot.data

import bot.model.Candle
import bot.model.Interval
import bot.model.TimedValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.nio.file.Files

class CsvStoreUpsertTest {
    private fun candle(t: Long, close: Double) =
        Candle(t, 100.0, 102.0, 99.0, close, 1.0, 100.0)

    @Test
    fun candleAppendRepairsOverlapAndKeepsSortedUniqueRows() {
        val dir = Files.createTempDirectory("candle-store-test").toFile()
        try {
            val store = CsvCandleStore(dir)
            store.append("BTCUSDT", Interval.M1, listOf(candle(120_000, 101.0), candle(0, 100.0)))
            store.append("BTCUSDT", Interval.M1, listOf(candle(60_000, 100.5), candle(120_000, 101.5)))
            val rows = store.load("BTCUSDT", Interval.M1)
            assertEquals(listOf(0L, 60_000L, 120_000L), rows.map { it.openTime })
            assertEquals(101.5, rows.last().close)
            assertEquals(120_000L, store.lastOpenTime("BTCUSDT", Interval.M1))
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun seriesAppendRepairsExistingTimestamp() {
        val dir = Files.createTempDirectory("series-store-test").toFile()
        try {
            val store = CsvSeriesStore(dir)
            store.append("BTC_funding", listOf(TimedValue(200, 0.1), TimedValue(100, 0.2)))
            store.append("BTC_funding", listOf(TimedValue(200, 0.3)))
            val rows = store.load("BTC_funding")
            assertEquals(listOf(100L, 200L), rows.map { it.time })
            assertEquals(0.3, rows.last().value)
            assertEquals(200L, store.lastTime("BTC_funding"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
