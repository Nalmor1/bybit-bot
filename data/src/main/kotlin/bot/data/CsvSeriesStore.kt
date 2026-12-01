package bot.data

import bot.model.TimedValue
import java.io.File

/** Простое CSV-хранилище временных рядов (funding, open interest). Файл: <dir>/<name>.csv, строки "time,value". */
class CsvSeriesStore(private val dir: File) {
    init { dir.mkdirs() }

    private fun file(name: String) = File(dir, "$name.csv")

    fun lastTime(name: String): Long? {
        val f = file(name)
        if (!f.exists()) return null
        val line = f.useLines { lines -> lines.lastOrNull { it.isNotBlank() } }
        return line?.substringBefore(',')?.toLongOrNull()
    }

    fun append(name: String, points: List<TimedValue>) {
        val last = lastTime(name)
        val fresh = points.filter { last == null || it.time > last }.sortedBy { it.time }
        if (fresh.isEmpty()) return
        val f = file(name)
        val isNew = !f.exists()
        f.appendText(buildString {
            if (isNew) appendLine(HEADER)
            for (p in fresh) appendLine("${p.time},${p.value}")
        })
    }

    fun load(name: String): List<TimedValue> {
        val f = file(name)
        if (!f.exists()) return emptyList()
        return f.useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.map { l ->
                val p = l.split(',')
                TimedValue(p[0].toLong(), p[1].toDouble())
            }.toList()
        }
    }

    private companion object {
        const val HEADER = "time,value"
    }
}
