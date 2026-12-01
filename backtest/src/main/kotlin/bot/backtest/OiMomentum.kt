package bot.backtest

import bot.model.Candle

/**
 * Импульс с притоком денег. За n свечей цена двигалась и open interest вырос не меньше oiPct -> вход по направлению цены
 * (в рынок приходят новые деньги). Выход, когда OI за n свечей перестал расти.
 * OI берётся с запаздыванием на одну свечу (в момент закрытия свечи значение OI за неё может быть ещё неокончательным).
 */
class OiMomentum(
    private val derivs: DerivData,
    private val barMillis: Long,
    private val n: Int,
    private val oiPct: Double,
    private val stopPct: Double? = null,
    private val takePct: Double? = null,
) : Strategy {
    init {
        require(barMillis > 0L) { "barMillis должен быть положительным" }
        require(n >= 1) { "n должен быть не меньше 1" }
        require(oiPct.isFinite() && oiPct > 0.0) { "oiPct должен быть конечным и положительным" }
        validateProtectivePercents(stopPct, takePct)
    }

    override val name: String = "OI-импульс($n, OI +${"%.1f".format(java.util.Locale.US, oiPct * 100)}%)"

    override fun onCandle(history: List<Candle>, position: Position?): Action {
        if (history.size <= n) return Action.Hold
        val closeTime = history.last().openTime + barMillis
        val oiNow = derivs.oiAt(closeTime - barMillis) ?: return Action.Hold
        val oiThen = derivs.oiAt(closeTime - barMillis * (n + 1)) ?: return Action.Hold
        if (oiThen <= 0.0) return Action.Hold
        val oiChg = oiNow / oiThen - 1
        if (position != null && oiChg <= 0.0) return Action.Exit
        if (oiChg < oiPct) return Action.Hold
        val priceChg = history.last().close / history[history.size - 1 - n].close - 1
        return when {
            priceChg > 0 -> Action.Enter(Side.LONG, stopPct, takePct)
            priceChg < 0 -> Action.Enter(Side.SHORT, stopPct, takePct)
            else -> Action.Hold
        }
    }
}
