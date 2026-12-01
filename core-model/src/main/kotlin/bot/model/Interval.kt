package bot.model

/** Таймфреймы. code — значение для API Bybit. */
enum class Interval(val code: String, val millis: Long) {
    M5("5", 300_000L),
    M15("15", 900_000L),
    H1("60", 3_600_000L),
    H4("240", 14_400_000L);

    companion object {
        fun fromCode(code: String): Interval =
            entries.firstOrNull { it.code == code }
                ?: error("Неизвестный интервал: $code (доступны: 5, 15, 60, 240)")
    }
}
