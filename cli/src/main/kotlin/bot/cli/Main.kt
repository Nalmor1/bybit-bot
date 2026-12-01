package bot.cli

import bot.data.CsvCandleStore
import bot.data.DataQuality
import bot.exchange.bybit.BybitPublicClient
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
          check    [--symbols BTCUSDT,ETHUSDT] [--intervals 1,3,5,15,60,240] [--out market-data]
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
        r.gaps.take(5).forEach { println("   пропуск: ${fmt(it.fromOpenTime)} -> ${fmt(it.toOpenTime)} (нет ${it.missingCandles} свечей)") }
    }
}
