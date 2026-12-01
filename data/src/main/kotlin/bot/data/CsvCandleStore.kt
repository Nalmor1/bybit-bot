package bot.data

import bot.model.Candle
import bot.model.Interval
import java.io.File

class CsvCandleStore(private val dir: File) : CandleStore {
    init { dir.mkdirs() }

    private fun file(symbol: String, interval: Interval) =
        File(dir, "${symbol}_${interval.code}.csv")

    override fun lastOpenTime(symbol: String, interval: Interval): Long? {
        val f = file(symbol, interval)
        if (!f.exists()) return null
        val line = f.useLines { lines -> lines.lastOrNull { it.isNotBlank() } }
        return line?.substringBefore(',')?.toLongOrNull()
    }

    override fun append(symbol: String, interval: Interval, candles: List<Candle>) {
        val last = lastOpenTime(symbol, interval)
        val fresh = candles.filter { last == null || it.openTime > last }.sortedBy { it.openTime }
        if (fresh.isEmpty()) return
        val f = file(symbol, interval)
        val isNew = !f.exists()
        f.appendText(buildString {
            if (isNew) appendLine(HEADER)
            for (c in fresh) {
                appendLine("${c.openTime},${c.open},${c.high},${c.low},${c.close},${c.volume},${c.turnover}")
            }
        })
    }

    override fun load(symbol: String, interval: Interval): List<Candle> {
        val f = file(symbol, interval)
        if (!f.exists()) return emptyList()
        return f.useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.map { l ->
                val p = l.split(',')
                Candle(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble(),
                    p[4].toDouble(), p[5].toDouble(), p[6].toDouble())
            }.toList()
        }
    }

    private companion object {
        const val HEADER = "openTime,open,high,low,close,volume,turnover"
    }
}
