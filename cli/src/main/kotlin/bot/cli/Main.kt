package bot.cli

import bot.data.CsvCandleStore
import bot.data.DataQuality
import bot.exchange.bybit.BybitPublicClient
import bot.model.CandleAggregator
import bot.model.Interval
import java.io.File
import java.time.Instant
import kotlin.system.exitProcess

private const val DAY_MS = 86_400_000L

fun main(args: Array<String>) {
    if (args.isEmpty()) return usage()
    try {
        val opts = parseOpts(args.drop(1))
        when (args[0]) {
            "download" -> download(opts)
            "check" -> check(opts)
            "aggregate" -> aggregate(opts)
            else -> usage()
        }
    } catch (e: Exception) {
        System.err.println("Ошибка: ${e.message}")
        exitProcess(1)
    }
}

private fun usage() {
    println(
        """
        Команды:
          download [--symbols BTCUSDT,ETHUSDT] [--intervals 1,3,5,15,60,240] [--days 365] [--out market-data]
          check    [--symbols BTCUSDT,ETHUSDT] [--intervals 1,3,5,10,15,60,240] [--days 365] [--out market-data]
          aggregate [--symbols BTCUSDT,ETHUSDT] [--out market-data]   (собирает 10m из 5m)
        Адрес API можно сменить переменной окружения BYBIT_BASE_URL.
        """.trimIndent()
    )
}

private fun parseOpts(list: List<String>): Map<String, String> {
    val m = mutableMapOf<String, String>()
    var i = 0
    while (i < list.size) {
        val k = list[i]
        require(k.startsWith("--") && i + 1 < list.size) { "Неверный параметр: $k" }
        m[k.removePrefix("--")] = list[i + 1]
        i += 2
    }
    return m
}

private fun symbols(o: Map<String, String>) =
    (o["symbols"] ?: "BTCUSDT,ETHUSDT").split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }

private fun intervals(o: Map<String, String>) =
    (o["intervals"] ?: "1,3,5,15,60,240").split(',').map { Interval.fromCode(it.trim()) }

private fun fmt(ms: Long?) = ms?.let { Instant.ofEpochMilli(it).toString() } ?: "-"

private fun download(o: Map<String, String>) {
    val base = System.getenv("BYBIT_BASE_URL") ?: "https://api.bybit.com"
    val client = BybitPublicClient(base)
    val store = CsvCandleStore(File(o["out"] ?: "market-data"))
    val days = (o["days"] ?: "365").toLong()

    for (symbol in symbols(o)) for (interval in intervals(o)) {
        require(interval.bybitNative) { "${interval.code}m нет у Bybit: используйте команду aggregate" }
        val now = System.currentTimeMillis()
        // Берём только закрытые свечи: текущую (незавершённую) пропускаем.
        val end = now - (now % interval.millis) - 1
        val last = store.lastOpenTime(symbol, interval)
        val start = if (last != null) last + interval.millis else now - days * DAY_MS
        if (start > end) {
            println("$symbol ${interval.code}: данные актуальны")
            continue
        }
        val candles = client.klinesRange(symbol, interval, start, end)
        store.append(symbol, interval, candles)
        println("$symbol ${interval.code}: добавлено ${candles.size} свечей (${fmt(candles.firstOrNull()?.openTime)} .. ${fmt(candles.lastOrNull()?.openTime)})")
    }
}

private fun check(o: Map<String, String>) {
    val store = CsvCandleStore(File(o["out"] ?: "market-data"))
    for (symbol in symbols(o)) for (interval in intervals(o)) {
        val candles = store.load(symbol, interval)
        if (candles.isEmpty()) {
            println("$symbol ${interval.code}: нет данных")
            continue
        }
        val r = DataQuality.check(candles, interval)
        println("$symbol ${interval.code}: ${r.count} свечей, ${fmt(r.firstOpenTime)} .. ${fmt(r.lastOpenTime)}, " +
            "пропусков=${r.gaps.size}, дубликатов=${r.duplicates}, битых=${r.badCandles} -> ${if (r.ok) "ОК" else "ПРОБЛЕМЫ"}")
        val days = (o["days"] ?: "365").toLong()
        val span = (r.lastOpenTime ?: 0L) - (r.firstOpenTime ?: 0L)
        if (span < days * DAY_MS * 99 / 100) {
            println("   ПЕРИОД НЕПОЛНЫЙ: охват ${span / DAY_MS} дн. из $days (удалите файл и повторите загрузку)")
        }
        r.gaps.take(5).forEach { println("   пропуск: ${fmt(it.fromOpenTime)} -> ${fmt(it.toOpenTime)} (нет ${it.missingCandles} свечей)") }
    }
}

private fun aggregate(o: Map<String, String>) {
    val store = CsvCandleStore(File(o["out"] ?: "market-data"))
    for (symbol in symbols(o)) {
        val source = store.load(symbol, Interval.M5)
        if (source.isEmpty()) {
            println("$symbol 10: нет данных 5m, сначала выполните download")
            continue
        }
        val built = CandleAggregator.aggregate(source, Interval.M5, Interval.M10)
        val before = store.lastOpenTime(symbol, Interval.M10)
        store.append(symbol, Interval.M10, built)
        val added = built.count { before == null || it.openTime > before }
        println("$symbol 10: добавлено $added свечей (${fmt(built.firstOrNull()?.openTime)} .. ${fmt(built.lastOrNull()?.openTime)})")
    }
}
