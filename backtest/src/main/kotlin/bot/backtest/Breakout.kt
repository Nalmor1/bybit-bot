package bot.backtest

import bot.model.Candle
import java.util.Locale

/**
 * Пробой диапазона (Donchian): close выше максимума последних n свечей — лонг, ниже минимума — шорт.
 * Вход только на свежем пробое (не повторяется, пока цена остаётся за границей). Разворот — по противоположному пробою.
 */
class Breakout(
    private val n: Int,
    private val stopPct: Double? = null,
    private val takePct: Double? = null,
) : Strategy {
    init {
        require(n >= 2) { "n должен быть не меньше 2" }
        validateProtectivePercents(stopPct, takePct)
    }

    override val name: String =
        "Пробой($n)" + (stopPct?.let { " стоп ${String.format(Locale.US, "%.2f", it * 100)}%" } ?: "") +
            (takePct?.let { " тейк ${String.format(Locale.US, "%.2f", it * 100)}%" } ?: "")

    private var prevSignal = 0

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        val size = history.size
        if (size <= n) return Action.Hold
        var hi = Double.NEGATIVE_INFINITY
        var lo = Double.POSITIVE_INFINITY
        for (i in size - 1 - n until size - 1) { // n свечей ДО текущей
            if (history[i].high > hi) hi = history[i].high
            if (history[i].low < lo) lo = history[i].low
        }
        val close = history[size - 1].close
        val sig = if (close > hi) 1 else if (close < lo) -1 else 0
        val prev = prevSignal
        prevSignal = sig
        if (sig == 0 || sig == prev) return Action.Hold
        return Action.Enter(if (sig > 0) Side.LONG else Side.SHORT, stopPct, takePct)
    }
}
