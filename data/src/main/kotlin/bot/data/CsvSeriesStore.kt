package bot.data

import bot.model.TimedValue
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** CSV-хранилище временных рядов (funding, open interest), с upsert по timestamp. */
class CsvSeriesStore(private val dir: File) {
    init { dir.mkdirs() }

    private fun file(name: String) = File(dir, "$name.csv")

    fun lastTime(name: String): Long? = load(name).maxOfOrNull { it.time }

    fun append(name: String, points: List<TimedValue>) {
        if (points.isEmpty()) return
        val target = file(name)
        val merged = LinkedHashMap<Long, TimedValue>()
        if (target.exists()) load(name).forEach { merged[it.time] = it }
        // Последнее загруженное значение побеждает при совпадении timestamp.
        points.forEach { point ->
            require(point.value.isFinite()) { "Неконечное значение ряда $name в ${point.time}" }
            merged[point.time] = point
        }
        val content = buildString {
            appendLine(HEADER)
            merged.values.sortedBy { it.time }.forEach { appendLine("${it.time},${it.value}") }
        }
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

    fun load(name: String): List<TimedValue> {
        val f = file(name)
        if (!f.exists()) return emptyList()
        return f.useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.map { line ->
                val p = line.split(',')
                require(p.size == 2) { "Повреждённая строка ряда в ${f.name}: $line" }
                TimedValue(p[0].toLong(), p[1].toDouble())
            }.toList()
        }
    }

    private companion object {
        const val HEADER = "time,value"
    }
}
