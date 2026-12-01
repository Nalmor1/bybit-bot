package bot.backtest

import bot.model.TimedValue

/** Ряды funding и open interest одного символа. Поиск по времени: последнее значение с time <= t. */
class DerivData(funding: List<TimedValue>, oi: List<TimedValue>) {
    private val fTime = LongArray(funding.size) { funding[it].time }
    private val fVal = DoubleArray(funding.size) { funding[it].value }
    private val oTime = LongArray(oi.size) { oi[it].time }
    private val oVal = DoubleArray(oi.size) { oi[it].value }

    fun fundingAt(t: Long): Double? = at(fTime, fVal, t)
    fun oiAt(t: Long): Double? = at(oTime, oVal, t)

    private fun at(times: LongArray, vals: DoubleArray, t: Long): Double? {
        var lo = 0
        var hi = times.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] <= t) lo = mid + 1 else hi = mid
        }
        return if (lo == 0) null else vals[lo - 1]
    }
}
