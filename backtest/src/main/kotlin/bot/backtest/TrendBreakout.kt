package bot.backtest

import bot.model.Candle
import java.util.Locale

/**
 * Donchian breakout accepted only in the direction of a fast/slow EMA regime.
 * A filtered opposite breakout exits an existing position rather than trapping it.
 */
class TrendBreakout(
    private val n: Int,
    private val fast: Int,
    private val slow: Int,
    private val stopPct: Double? = null,
    private val takePct: Double? = null,
) : Strategy {
    init {
        require(n >= 2) { "n должен быть не меньше 2" }
        require(fast >= 1 && fast < slow) { "fast должен быть меньше slow" }
        validateProtectivePercents(stopPct, takePct)
    }

    override val name: String =
        "TrendBreakout($n, EMA $fast/$slow)" +
            (stopPct?.let { " стоп ${String.format(Locale.US, "%.2f", it * 100)}%" } ?: "") +
            (takePct?.let { " тейк ${String.format(Locale.US, "%.2f", it * 100)}%" } ?: "")

    private val breakout = Breakout(n, stopPct, takePct)
    private val kFast = 2.0 / (fast + 1)
    private val kSlow = 2.0 / (slow + 1)
    private var emaFast = 0.0
    private var emaSlow = 0.0
    private var count = 0

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        val close = history.last().close
        if (count++ == 0) {
            emaFast = close
            emaSlow = close
        } else {
            emaFast += kFast * (close - emaFast)
            emaSlow += kSlow * (close - emaSlow)
        }

        val signal = breakout.onCandle(history, position)
        if (signal !is Action.Enter) return signal

        val trendAllows = when (signal.side) {
            Side.LONG -> emaFast > emaSlow
            Side.SHORT -> emaFast < emaSlow
        }
        if (trendAllows) return signal

        // Do not ignore a genuine reversal signal while holding the opposite side.
        return if (position != null && position.side != signal.side) Action.Exit else Action.Hold
    }
}
