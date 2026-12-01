package bot.data

import bot.model.Candle
import bot.model.Interval

/** Хранилище свечей. Сейчас CSV-файлы; позже можно заменить на базу, не трогая остальной код. */
interface CandleStore {
    fun lastOpenTime(symbol: String, interval: Interval): Long?
    fun append(symbol: String, interval: Interval, candles: List<Candle>)
    fun load(symbol: String, interval: Interval): List<Candle>
}
