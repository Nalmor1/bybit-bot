package bot.model

/** Таймфреймы. code — значение для API Bybit. bybitNative=false: интервала нет у Bybit, собирается из более мелкого. */
enum class Interval(val code: String, val millis: Long, val bybitNative: Boolean = true) {
    M1("1", 60_000L),
    M3("3", 180_000L),
    M5("5", 300_000L),
    M10("10", 600_000L, bybitNative = false),
    M15("15", 900_000L),
    H1("60", 3_600_000L),
    H4("240", 14_400_000L);

    companion object {
        fun fromCode(code: String): Interval =
            entries.firstOrNull { it.code == code }
                ?: error("Неизвестный интервал: $code (доступны: 1, 3, 5, 10, 15, 60, 240)")
    }
}
