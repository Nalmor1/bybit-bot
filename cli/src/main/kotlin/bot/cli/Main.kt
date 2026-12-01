package bot.cli

import bot.backtest.Backtester
import bot.backtest.Candidate
import bot.backtest.CostModel
import bot.backtest.EmaCross
import bot.backtest.Stats
import bot.backtest.StatsCalc
import bot.backtest.WalkForward
import bot.data.CsvCandleStore
import bot.data.DataQuality
import bot.exchange.bybit.BybitPublicClient
import bot.model.Candle
import bot.model.CandleAggregator
import bot.model.Interval
import java.io.File
import java.time.Instant
import java.util.Locale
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
            "backtest" -> backtest(opts)
            "walkforward" -> walkforward(opts)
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
          backtest [--symbol BTCUSDT] [--interval 5] [--fast 9] [--slow 21] [--stop 0.004] [--take 0.006]
                   [--fee 0.00055] [--slip 0.0001] [--days N] [--out market-data]
          walkforward [--symbol BTCUSDT] [--interval 5] [--train-days 60] [--test-days 30]
                   [--fee 0.00055] [--slip 0.0001] [--days N] [--out market-data]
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

private fun loadCandles(o: Map<String, String>, symbol: String, interval: Interval): List<Candle> {
    val all = CsvCandleStore(File(o["out"] ?: "market-data")).load(symbol, interval)
    val days = o["days"]?.toLongOrNull() ?: return all
    if (all.isEmpty()) return all
    val from = all.last().openTime - days * DAY_MS
    return all.filter { it.openTime >= from }
}

private fun costsFrom(o: Map<String, String>) =
    CostModel(takerFee = o["fee"]?.toDouble() ?: 0.00055, slippage = o["slip"]?.toDouble() ?: 0.0001)

private fun pct(x: Double) = String.format(Locale.US, "%+.2f%%", x * 100)

private fun printStats(st: Stats, prefix: String = "  ") {
    val pf = if (st.profitFactor.isInfinite()) "inf" else String.format(Locale.US, "%.2f", st.profitFactor)
    println("${prefix}сделок: ${st.trades}, доля прибыльных: ${String.format(Locale.US, "%.1f", st.winRate * 100)}%")
    println("${prefix}до комиссий: ${pct(st.grossSum)}, комиссии: -${String.format(Locale.US, "%.2f", st.feeSum * 100)}%, итог после комиссий: ${pct(st.netSum)}")
    println("${prefix}средняя сделка после комиссий: ${String.format(Locale.US, "%+.4f", st.avgNet * 100)}%, profit factor: $pf, макс. просадка: ${String.format(Locale.US, "%.2f", st.maxDrawdown * 100)}%")
}

private fun backtest(o: Map<String, String>) {
    val symbol = (o["symbol"] ?: "BTCUSDT").uppercase()
    val interval = Interval.fromCode(o["interval"] ?: "5")
    val candles = loadCandles(o, symbol, interval)
    require(candles.isNotEmpty()) { "нет данных $symbol ${interval.code}m, сначала download" }
    val strategy = EmaCross(
        fast = o["fast"]?.toInt() ?: 9,
        slow = o["slow"]?.toInt() ?: 21,
        stopPct = o["stop"]?.toDouble(),
        takePct = o["take"]?.toDouble(),
    )
    val costs = costsFrom(o)
    val trades = Backtester.run(candles, strategy, costs)
    println("$symbol ${interval.code}m, ${strategy.name}, период ${fmt(candles.first().openTime)} .. ${fmt(candles.last().openTime)}")
    println("комиссия ${costs.takerFee * 100}% за сторону, проскальзывание ${costs.slippage * 100}% за сторону")
    printStats(StatsCalc.of(trades))
    println("(суммы — в % от размера позиции, без плеча)")
}

private fun walkforward(o: Map<String, String>) {
    val symbol = (o["symbol"] ?: "BTCUSDT").uppercase()
    val interval = Interval.fromCode(o["interval"] ?: "5")
    val candles = loadCandles(o, symbol, interval)
    require(candles.isNotEmpty()) { "нет данных $symbol ${interval.code}m, сначала download" }
    val trainDays = o["train-days"]?.toLong() ?: 60
    val testDays = o["test-days"]?.toLong() ?: 30
    val costs = costsFrom(o)

    val candidates = ArrayList<Candidate>()
    for (f in listOf(5, 8, 12)) for (s in listOf(21, 34, 55)) for (stop in listOf<Double?>(null, 0.004)) {
        val label = "EMA($f/$s)" + (stop?.let { " стоп ${it * 100}%" } ?: "")
        candidates.add(Candidate(label) { EmaCross(f, s, stop) })
    }
    val res = WalkForward.run(candles, interval.millis, candidates, trainDays * DAY_MS, testDays * DAY_MS, 200, costs)
    println("$symbol ${interval.code}m, walk-forward: обучение $trainDays дн., тест $testDays дн., вариантов ${candidates.size}")
    println("комиссия ${costs.takerFee * 100}% за сторону, проскальзывание ${costs.slippage * 100}% за сторону")
    if (res.windows.isEmpty()) {
        println("Данных мало: нужно больше ${trainDays + testDays} дней")
        return
    }
    for (w in res.windows) {
        val what = w.bestLabel ?: "на обучении все варианты в минусе, стоим в стороне"
        println("${fmt(w.testFrom).take(10)} .. ${fmt(w.testTo).take(10)}: $what | обучение ${pct(w.trainStats.netSum)} | тест ${pct(w.testStats.netSum)} (${w.testStats.trades} сд.)")
    }
    println("ИТОГО вне выборки (тестовые окна):")
    printStats(StatsCalc.of(res.oosTrades))
    val startIdx = candles.indexOfFirst { it.openTime >= res.windows.first().testFrom }
    if (startIdx >= 0) {
        val bh = candles.last().close / candles[startIdx].open - 1
        println("Для сравнения: просто купить и держать весь тестовый период: ${pct(bh)}")
    }
}
