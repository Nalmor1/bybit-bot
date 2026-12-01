package bot.exchange.bybit

import bot.model.Interval
import kotlin.test.Test
import kotlin.test.assertFailsWith

class BybitPublicClientValidationTest {
    private val client = BybitPublicClient()

    @Test
    fun rejectsInvalidKlineParametersBeforeNetworkAccess() {
        assertFailsWith<IllegalArgumentException> {
            client.klines("BTCUSDT", Interval.M5, limit = 1001)
        }
        assertFailsWith<IllegalArgumentException> {
            client.klines("btc/usdt", Interval.M5)
        }
        assertFailsWith<IllegalArgumentException> {
            client.klines("BTCUSDT", Interval.M5, startMs = 2, endMs = 1)
        }
    }

    @Test
    fun rejectsInvalidRangeAndPauseParametersBeforeNetworkAccess() {
        assertFailsWith<IllegalArgumentException> {
            client.klinesRange("BTCUSDT", Interval.M5, fromMs = 10, toMs = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            client.fundingRange("BTCUSDT", fromMs = 0, toMs = 0, pauseMs = -1)
        }
        assertFailsWith<IllegalArgumentException> {
            client.openInterestRange("BTCUSDT", "2h", fromMs = 0, toMs = 0)
        }
    }
}
