package bot.backtest

import java.util.Locale

/** Фиксированные сетки параметров для walk-forward. Менять их после просмотра результатов нельзя: это подгонка. */
object Grids {
    val names = listOf("ema", "breakout", "trendbreakout", "boll")

    /** Стратегии на данных Bybit (funding, open interest): нужны ряды и длина свечи. */
    val derivNames = listOf("funding", "oi")

    private fun p(x: Double) = String.format(Locale.US, "%.2f", x * 100)

    fun byName(name: String, derivs: DerivData? = null, barMillis: Long = 0L): List<Candidate> = when (name) {
        "ema" -> ema()
        // Fixed TraderXO scanner EMA cross; no parameter selection on the evaluation folds.
        "ema12_25" -> listOf(Candidate("TraderXO EMA(12/25)") { EmaCross(12, 25) })
        "breakout" -> breakout()
        "trendbreakout" -> trendBreakout()
        "boll" -> boll()
        "funding" -> funding(requireNotNull(derivs) { "для funding нужны данные: сначала download-deriv" }, barMillis)
        "oi" -> oi(requireNotNull(derivs) { "для oi нужны данные: сначала download-deriv" }, barMillis)
        else -> error("Неизвестная стратегия: $name (доступны: ${(names + derivNames).joinToString(", ")}, all)")
    }

    private fun p3(x: Double) = String.format(Locale.US, "%.3f", x * 100)

    /** Funding-откат: порог 0,015% / 0,03% / 0,05% за период, стоп без или 3%. Сетка зафиксирована заранее. */
    fun funding(d: DerivData, barMillis: Long): List<Candidate> {
        val out = ArrayList<Candidate>()
        for (thr in listOf(0.00015, 0.0003, 0.0005)) for (stop in listOf<Double?>(null, 0.03)) {
            out.add(Candidate("Funding(${p3(thr)}%)" + (stop?.let { " стоп ${p(it)}%" } ?: "")) { FundingFade(d, barMillis, thr, stop) })
        }
        return out
    }

    /** OI-импульс: окно 6/18/42 свечи, рост OI 1% / 3%, стоп без или 3%. Сетка зафиксирована заранее. */
    fun oi(d: DerivData, barMillis: Long): List<Candidate> {
        val out = ArrayList<Candidate>()
        for (n in listOf(6, 18, 42)) for (pctOi in listOf(0.01, 0.03)) for (stop in listOf<Double?>(null, 0.03)) {
            out.add(Candidate("OI($n, +${p(pctOi)}%)" + (stop?.let { " стоп ${p(it)}%" } ?: "")) { OiMomentum(d, barMillis, n, pctOi, stop) })
        }
        return out
    }

    fun ema(): List<Candidate> {
        val out = ArrayList<Candidate>()
        for (f in listOf(5, 8, 12)) for (s in listOf(21, 25, 34, 55)) for (stop in listOf<Double?>(null, 0.004)) {
            out.add(Candidate("EMA($f/$s)" + (stop?.let { " стоп ${p(it)}%" } ?: "")) { EmaCross(f, s, stop) })
        }
        return out
    }

    fun breakout(): List<Candidate> {
        val out = ArrayList<Candidate>()
        for (n in listOf(20, 50, 100, 200)) for (stop in listOf<Double?>(0.003, 0.006, null)) for (take in listOf<Double?>(null, 0.006)) {
            val label = "Пробой($n)" + (stop?.let { " стоп ${p(it)}%" } ?: "") + (take?.let { " тейк ${p(it)}%" } ?: "")
            out.add(Candidate(label) { Breakout(n, stop, take) })
        }
        return out
    }


    /** Donchian breakout gated by EMA trend regime; grid fixed before OOS evaluation. */
    fun trendBreakout(): List<Candidate> {
        val out = ArrayList<Candidate>()
        for (n in listOf(20, 50, 100))
            for ((fast, slow) in listOf(20 to 50, 50 to 100))
                for (stop in listOf<Double?>(0.003, 0.006, null))
                    for (take in listOf<Double?>(null, 0.006)) {
                        val label = "TrendBreakout($n, EMA $fast/$slow)" +
                            (stop?.let { " стоп ${p(it)}%" } ?: "") +
                            (take?.let { " тейк ${p(it)}%" } ?: "")
                        out.add(Candidate(label) { TrendBreakout(n, fast, slow, stop, take) })
                    }
        return out
    }

    fun boll(): List<Candidate> {
        val out = ArrayList<Candidate>()
        for (n in listOf(20, 50)) for (k in listOf(2.0, 2.5, 3.0)) for (stop in listOf<Double?>(0.003, 0.006, null)) {
            val label = "Возврат($n, ${String.format(Locale.US, "%.1f", k)})" + (stop?.let { " стоп ${p(it)}%" } ?: "")
            out.add(Candidate(label) { BollingerRevert(n, k, stop) })
        }
        return out
    }
}
