package bot.model

/** Одна свеча. openTime — время открытия в миллисекундах (UTC). */
data class Candle(
    val openTime: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val turnover: Double,
)
