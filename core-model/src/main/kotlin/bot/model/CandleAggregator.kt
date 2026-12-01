package bot.model

/** Сборка старших свечей из младших (например, 10m из 5m). Берутся только полные и непрерывные группы. */
object CandleAggregator {
    fun aggregate(source: List<Candle>, from: Interval, to: Interval): List<Candle> {
        require(to.millis > from.millis && to.millis % from.millis == 0L) {
            "Нельзя собрать ${to.code}m из ${from.code}m"
        }
        val ratio = (to.millis / from.millis).toInt()
        val groups = source.sortedBy { it.openTime }
            .groupBy { it.openTime - Math.floorMod(it.openTime, to.millis) }

        val result = ArrayList<Candle>()
        for ((bucket, list) in groups) {
            if (list.size != ratio) continue
            val continuous = list.indices.all { list[it].openTime == bucket + it * from.millis }
            if (!continuous) continue
            result.add(
                Candle(
                    openTime = bucket,
                    open = list.first().open,
                    high = list.maxOf { it.high },
                    low = list.minOf { it.low },
                    close = list.last().close,
                    volume = list.sumOf { it.volume },
                    turnover = list.sumOf { it.turnover },
                )
            )
        }
        return result
    }
}
