package bot.data

import bot.model.Candle
import bot.model.Interval
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * CSV-хранилище свечей.
 * Повторная загрузка перекрывающегося диапазона обновляет существующие строки,
 * а не теряет исправления Bybit и не создаёт дубликаты.
 */
class CsvCandleStore(private val dir: File) : CandleStore {
    init { dir.mkdirs() }

    private fun file(symbol: String, interval: Interval) =
        File(dir, "${symbol}_${interval.code}.csv")

    override fun lastOpenTime(symbol: String, interval: Interval): Long? =
        load(symbol, interval).maxOfOrNull { it.openTime }

    override fun append(symbol: String, interval: Interval, candles: List<Candle>) {
        if (candles.isEmpty()) return
        val f = file(symbol, interval)
        val merged = LinkedHashMap<Long, Candle>()
        if (f.exists()) load(symbol, interval).forEach { merged[it.openTime] = it }
        // Новые значения намеренно имеют приоритет: биржа могла исправить свечу.
        candles.forEach { candle ->
            require(
                listOf(candle.open, candle.high, candle.low, candle.close, candle.volume, candle.turnover)
                    .all { it.isFinite() }
            ) { "Неконечное значение свечи ${candle.openTime}" }
            merged[candle.openTime] = candle
        }
        writeAtomically(f, buildString {
            appendLine(HEADER)
            merged.values.sortedBy { it.openTime }.forEach { c ->
                appendLine("${c.openTime},${c.open},${c.high},${c.low},${c.close},${c.volume},${c.turnover}")
            }
        })
    }

    override fun load(symbol: String, interval: Interval): List<Candle> {
        val f = file(symbol, interval)
        if (!f.exists()) return emptyList()
        return f.useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.map { line ->
                val p = line.split(',')
                require(p.size == 7) { "Повреждённая строка свечи в ${f.name}: $line" }
                Candle(
                    p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble(),
                    p[4].toDouble(), p[5].toDouble(), p[6].toDouble()
                )
            }.toList()
        }
    }

    private fun writeAtomically(target: File, content: String) {
        val temp = File.createTempFile(target.name, ".tmp", dir)
        try {
            temp.writeText(content)
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private companion object {
        const val HEADER = "openTime,open,high,low,close,volume,turnover"
    }
}
