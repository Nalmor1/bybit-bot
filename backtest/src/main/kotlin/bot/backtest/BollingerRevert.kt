package bot.backtest

import bot.model.Candle
import java.util.Locale
import kotlin.math.sqrt

/**
 * Возврат к среднему: close ниже среднего на k стандартных отклонений (за n свечей) — лонг, выше на k — шорт.
 * Выход, когда close возвращается к среднему. Вход только при свежем выходе за границу.
 */
class BollingerRevert(
    private val n: Int,
    private val k: Double,
    private val stopPct: Double? = null,
) : Strategy {
    init {
        require(n >= 2) { "n должен быть не меньше 2" }
        require(k.isFinite() && k > 0.0) { "k должен быть конечным и положительным" }
        validateProtectivePercents(stopPct, null)
    }

    override val name: String =
        "Возврат($n, ${String.format(Locale.US, "%.1f", k)})" +
            (stopPct?.let { " стоп ${String.format(Locale.US, "%.2f", it * 100)}%" } ?: "")

    private var prevState = 0

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        val size = history.size
        if (size < n) return Action.Hold
        var sum = 0.0
        for (i in size - n until size) sum += history[i].close
        val mean = sum / n
        var sq = 0.0
        for (i in size - n until size) {
            val d = history[i].close - mean
            sq += d * d
        }
        val sd = sqrt(sq / n)
        if (sd <= 0.0) return Action.Hold
        val z = (history[size - 1].close - mean) / sd

        val state = if (z < -k) -1 else if (z > k) 1 else 0
        val prev = prevState
        prevState = state

        if (position != null) {
            if ((position.side == Side.LONG && z >= 0) || (position.side == Side.SHORT && z <= 0)) return Action.Exit
        }
        if (state == 0 || state == prev) return Action.Hold
        return Action.Enter(if (state < 0) Side.LONG else Side.SHORT, stopPct, null)
    }
}
