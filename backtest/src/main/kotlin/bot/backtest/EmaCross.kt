package bot.backtest

import bot.model.Candle

/** Эталонная стратегия: пересечение двух EMA по close. Вверх — лонг, вниз — шорт (с разворотом). Нужна как нижняя планка. */
class EmaCross(
    private val fast: Int,
    private val slow: Int,
    private val stopPct: Double? = null,
    private val takePct: Double? = null,
) : Strategy {
    init {
        require(fast in 1 until slow) { "fast должен быть меньше slow" }
        validateProtectivePercents(stopPct, takePct)
    }

    override val name: String =
        "EMA($fast/$slow)" + (stopPct?.let { " стоп ${"%.2f".format(java.util.Locale.US, it * 100)}%" } ?: "") +
            (takePct?.let { " тейк ${"%.2f".format(java.util.Locale.US, it * 100)}%" } ?: "")

    private val kFast = 2.0 / (fast + 1)
    private val kSlow = 2.0 / (slow + 1)
    private var emaFast = 0.0
    private var emaSlow = 0.0
    private var count = 0
    private var prevSign = 0

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        val close = history.last().close
        count++
        if (count == 1) {
            emaFast = close
            emaSlow = close
        } else {
            emaFast += kFast * (close - emaFast)
            emaSlow += kSlow * (close - emaSlow)
        }
        if (count < slow) return Action.Hold // прогрев

        val diff = emaFast - emaSlow
        val sign = if (diff > 0) 1 else if (diff < 0) -1 else 0
        if (sign == 0) return Action.Hold
        val prev = prevSign
        prevSign = sign
        if (prev == 0 || prev == sign) return Action.Hold
        return Action.Enter(if (sign > 0) Side.LONG else Side.SHORT, stopPct, takePct)
    }
}
