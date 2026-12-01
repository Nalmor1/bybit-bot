package bot.backtest

import bot.model.TimedValue

/** Time series for one symbol. Queries return the last observation with time <= t. */
class DerivData(funding: List<TimedValue>, oi: List<TimedValue>) {
    private val fTime: LongArray
    private val fVal: DoubleArray
    private val oTime: LongArray
    private val oVal: DoubleArray

    init {
        validateSeries("funding", funding) { true }
        validateSeries("open interest", oi) { it >= 0.0 }
        fTime = LongArray(funding.size) { funding[it].time }
        fVal = DoubleArray(funding.size) { funding[it].value }
        oTime = LongArray(oi.size) { oi[it].time }
        oVal = DoubleArray(oi.size) { oi[it].value }
    }

    fun fundingAt(t: Long): Double? = at(fTime, fVal, t)
    fun oiAt(t: Long): Double? = at(oTime, oVal, t)

    /** Sum funding events in (from, to], or (from, to) when toInclusive is false. */
    fun fundingSum(from: Long, to: Long, toInclusive: Boolean): Double {
        require(to >= from) { "конец диапазона funding раньше начала" }
        var i = firstAfter(fTime, from)
        var sum = 0.0
        while (i < fTime.size && (if (toInclusive) fTime[i] <= to else fTime[i] < to)) {
            sum += fVal[i]
            i++
        }
        return sum
    }

    private fun validateSeries(name: String, values: List<TimedValue>, validValue: (Double) -> Boolean) {
        for (i in values.indices) {
            val p = values[i]
            require(p.value.isFinite() && validValue(p.value)) { "$name: недопустимое значение в позиции $i" }
            if (i > 0) require(p.time > values[i - 1].time) {
                "$name: временные метки должны строго возрастать; ошибка в позиции $i"
            }
        }
    }

    /** Index of first element with time > t. */
    private fun firstAfter(times: LongArray, t: Long): Int {
        var lo = 0
        var hi = times.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] <= t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun at(times: LongArray, vals: DoubleArray, t: Long): Double? {
        val index = firstAfter(times, t)
        return if (index == 0) null else vals[index - 1]
    }
}
