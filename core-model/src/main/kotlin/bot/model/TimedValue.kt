package bot.model

/** Точка временного ряда: время в мс (UTC) и значение (funding rate, open interest и т.п.). */
data class TimedValue(val time: Long, val value: Double)
