package bot.cli

import bot.backtest.Backtester
import bot.backtest.BollingerRevert
import bot.backtest.Breakout
import bot.backtest.Grids
import bot.backtest.Strategy
import bot.backtest.CostModel
import bot.backtest.DerivData
import bot.backtest.EmaCross
import bot.backtest.Stats
import bot.backtest.StatsCalc
import bot.backtest.WalkForward
import bot.data.CsvCandleStore
import bot.data.CsvSeriesStore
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
            "download-deriv" -> downloadDeriv(opts)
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
          download [--symbols BTCUSDT,ETHUSDT] [--intervals 1,3,5,15,60,240] [--days 365] [--refresh-days N] [--out market-data]
          check    [--symbols BTCUSDT,ETHUSDT] [--intervals 1,3,5,10,15,60,240] [--days 365] [--out market-data]
          aggregate [--symbols BTCUSDT,ETHUSDT] [--out market-data]   (собирает 10m из 5m)
          download-deriv [--symbols BTCUSDT,ETHUSDT] [--days 1460] [--refresh-days N] [--out market-data]   (funding и open interest 4h)
          backtest [--strategy ema|breakout|boll] [--symbol BTCUSDT] [--interval 5]
                   ema: [--fast 9] [--slow 21]; breakout: [--n 20]; boll: [--n 20] [--k 2.0]
                   [--stop 0.004] [--take 0.006] [--fee 0.00055] [--slip 0.0001] [--funding on|off] [--days N] [--out market-data]
          walkforward [--strategy ema|breakout|trendbreakout|boll|funding|oi|all] [--symbol BTCUSDT] [--interval 5] [--train-days 60] [--test-days 30]
                   [--fee 0.00055] [--slip 0.0001] [--funding on|off] [--min-train-trades 3] [--days N] [--out market-data]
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
    val days = (o["days"] ?: "365").toLong().also { require(it > 0) { "--days должен быть больше 0" } }
    val refreshDays = o["refresh-days"]?.toLong()?.also { require(it > 0) { "--refresh-days должен быть больше 0" } }

    for (symbol in symbols(o)) for (interval in intervals(o)) {
        require(interval.bybitNative) { "${interval.code}m нет у Bybit: используйте команду aggregate" }
        val now = System.currentTimeMillis()
        // Берём только закрытые свечи: текущую (незавершённую) пропускаем.
        val end = now - (now % interval.millis) - 1
        val last = store.lastOpenTime(symbol, interval)
        // Перекачиваем последние 3 свечи: Bybit может уточнить уже закрытые данные,
        // а upsert в CSV обновит их без дубликатов.
        val start = when {
            last == null -> now - days * DAY_MS
            refreshDays != null -> now - refreshDays * DAY_MS
            else -> maxOf(0L, last - 3L * interval.millis)
        }
        if (start > end) {
            println("$symbol ${interval.code}: данные актуальны")
            continue
        }
        val candles = client.klinesRange(symbol, interval, start, end)
        store.append(symbol, interval, candles)
        println("$symbol ${interval.code}: получено/обновлено ${candles.size} свечей (${fmt(candles.firstOrNull()?.openTime)} .. ${fmt(candles.lastOrNull()?.openTime)})")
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
            "пропусков=${r.gaps.size}, дубликатов=${r.duplicates}, не по порядку=${r.outOfOrder}, " +
            "битых=${r.badCandles}, неверное время=${r.unalignedTimestamps}, незакрытых=${r.unfinishedCandles} -> ${if (r.ok) "ОК" else "ПРОБЛЕМЫ"}")
        val days = (o["days"] ?: "365").toLong()
        val span = (r.lastOpenTime ?: 0L) - (r.firstOpenTime ?: 0L)
        if (span < days * DAY_MS * 99 / 100) {
            println("   ПЕРИОД НЕПОЛНЫЙ: охват ${span / DAY_MS} дн. из $days (для дозагрузки/ремонта: download --symbols $symbol --intervals ${interval.code} --refresh-days $days)")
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
    if (all.isEmpty()) return all
    val days = o["days"]?.toLong()?.also { require(it > 0) { "--days должен быть больше 0" } }
    val selected = if (days == null) all else {
        val from = all.last().openTime - days * DAY_MS
        all.filter { it.openTime >= from }
    }
    val quality = DataQuality.check(selected, interval)
    require(quality.ok) {
        "данные $symbol ${interval.code}m не прошли проверку: пропусков=${quality.gaps.size}, " +
            "дубликатов=${quality.duplicates}, не по порядку=${quality.outOfOrder}, " +
            "битых=${quality.badCandles}, неверное время=${quality.unalignedTimestamps}, " +
            "незакрытых=${quality.unfinishedCandles}. Выполните check и исправьте/перекачайте данные."
    }
    return selected
}

private fun costsFrom(o: Map<String, String>, symbol: String? = null): CostModel {
    val fundingOn = (o["funding"] ?: "off").lowercase() in setOf("on", "yes", "1", "true")
    val funding = if (fundingOn) {
        requireNotNull(symbol) { "для --funding on нужен символ" }
        val series = CsvSeriesStore(File(o["out"] ?: "market-data")).load("${symbol}_funding")
        require(series.isNotEmpty()) { "нет данных funding для $symbol, сначала download-deriv" }
        DerivData(series, emptyList())
    } else null
    return CostModel(takerFee = o["fee"]?.toDouble() ?: 0.00055, slippage = o["slip"]?.toDouble() ?: 0.0001, funding = funding)
}

private fun pct(x: Double) = String.format(Locale.US, "%+.2f%%", x * 100)

private fun printWorstDrawdownTrade(trades: List<bot.backtest.Trade>) {
    if (trades.isEmpty()) return
    var equity = 1.0
    var equityPeak = 1.0
    var worstDrawdown = 0.0
    var worstTrade: bot.backtest.Trade? = null
    var worstPeak = 1.0
    var worstTrough = 1.0
    var worstStage = ""

    for (trade in trades) {
        val fraction = trade.capitalFraction.coerceIn(0.0, 1.0)
        val favorableEquity = equity * (1.0 + fraction * trade.maxFavorableExcursion)
        if (favorableEquity > equityPeak) equityPeak = favorableEquity
        val adverseLoss = trade.maxAdverseExcursion + trade.fees + trade.funding.coerceAtLeast(0.0)
        val adverseEquity = equity * (1.0 - fraction * adverseLoss)
        val adverseDrawdown = if (equityPeak > 0.0) 1.0 - adverseEquity / equityPeak else 0.0
        if (adverseDrawdown > worstDrawdown) {
            worstDrawdown = adverseDrawdown
            worstTrade = trade
            worstPeak = equityPeak
            worstTrough = adverseEquity
            worstStage = "внутри сделки"
        }
        equity *= (1.0 + fraction * trade.net).coerceAtLeast(0.0)
        if (equity > equityPeak) equityPeak = equity
        val realizedDrawdown = if (equityPeak > 0.0) 1.0 - equity / equityPeak else 0.0
        if (realizedDrawdown > worstDrawdown) {
            worstDrawdown = realizedDrawdown
            worstTrade = trade
            worstPeak = equityPeak
            worstTrough = equity
            worstStage = "после закрытия"
        }
    }

    val trade = worstTrade ?: return
    println("  худшая просадка ${String.format(Locale.US, "%.2f", worstDrawdown * 100)}% ($worstStage), пик equity ${String.format(Locale.US, "%.5f", worstPeak)}, минимум ${String.format(Locale.US, "%.5f", worstTrough)}")
    println("    сделка: ${trade.side} ${fmt(trade.entryTime)} -> ${fmt(trade.exitTime)}, ${trade.reason}; вход ${trade.entryPrice}, выход ${trade.exitPrice}")
    println("    MAE ${String.format(Locale.US, "%.2f", trade.maxAdverseExcursion * 100)}%, MFE ${String.format(Locale.US, "%.2f", trade.maxFavorableExcursion * 100)}%, доля капитала ${String.format(Locale.US, "%.2f", trade.capitalFraction * 100)}%, PnL ${pct(trade.net)}, комиссии ${pct(trade.fees)}, funding ${pct(trade.funding)}")
}

private fun printStats(st: Stats, prefix: String = "  ") {
    val pf = if (st.profitFactor.isInfinite()) "inf" else String.format(Locale.US, "%.2f", st.profitFactor)
    println("${prefix}сделок: ${st.trades}, доля прибыльных: ${String.format(Locale.US, "%.1f", st.winRate * 100)}%")
    println("${prefix}до комиссий (с учётом проскальзывания): ${pct(st.grossSum)}, комиссии: -${String.format(Locale.US, "%.2f", st.feeSum * 100)}%, итог после комиссий: ${pct(st.netSum)}")
    if (st.fundingSum != 0.0) println("${prefix}funding за удержание: ${pct(-st.fundingSum)} (уже учтён в итоге)")
    println("${prefix}средняя сделка после комиссий: ${String.format(Locale.US, "%+.4f", st.avgNet * 100)}%, profit factor: $pf, макс. просадка аддитивного PnL (не equity): ${String.format(Locale.US, "%.2f", st.maxDrawdown * 100)}%")
    println("${prefix}доходность при риске 0,25% капитала на сделку: ${pct(st.compoundedReturn)}, максимальная просадка капитала с учётом движения внутри сделки: ${String.format(Locale.US, "%.2f", st.compoundedDrawdown * 100)}%")
}

private fun backtest(o: Map<String, String>) {
    val symbol = (o["symbol"] ?: "BTCUSDT").uppercase()
    val interval = Interval.fromCode(o["interval"] ?: "5")
    val candles = loadCandles(o, symbol, interval)
    require(candles.isNotEmpty()) { "нет данных $symbol ${interval.code}m, сначала download" }
    val stop = o["stop"]?.toDouble()
    val take = o["take"]?.toDouble()
    val strategy: Strategy = when (val name = o["strategy"] ?: "ema") {
        "ema" -> EmaCross(o["fast"]?.toInt() ?: 9, o["slow"]?.toInt() ?: 21, stop, take)
        "breakout" -> Breakout(o["n"]?.toInt() ?: 20, stop, take)
        "boll" -> BollingerRevert(o["n"]?.toInt() ?: 20, o["k"]?.toDouble() ?: 2.0, stop)
        else -> error("Неизвестная стратегия: $name (доступны: ema, breakout, boll)")
    }
    val costs = costsFrom(o, symbol)
    val trades = Backtester.run(candles, strategy, costs, barMillis = interval.millis)
    println("$symbol ${interval.code}m, ${strategy.name}, период ${fmt(candles.first().openTime)} .. ${fmt(candles.last().openTime)}")
    println("комиссия ${costs.takerFee * 100}% за сторону, проскальзывание ${costs.slippage * 100}% за сторону")
    println("управление риском: 0,25% капитала на сделку, стоп по умолчанию 2%, без плеча, максимум 100% капитала в позиции; обучение и OOS ограничены просадкой 15%")
    println(if (costs.funding != null) "funding: учтён в P&L" else "funding: не учтён (включить: --funding on)")
    printStats(StatsCalc.of(trades))
    println("(результаты по сделкам взвешены по фактической доле капитала в позиции; плечо не используется)")
}

private const val WARMUP_BARS = 300

private fun loadDerivs(o: Map<String, String>, symbol: String, strategy: String): DerivData {
    val store = CsvSeriesStore(File(o["out"] ?: "market-data"))
    // Load only the series required by this strategy. An unrelated or damaged
    // derivative file must not prevent the other strategy from running.
    val funding = if (strategy == "funding") store.load("${symbol}_funding") else emptyList()
    val oi = if (strategy == "oi") store.load("${symbol}_oi4h") else emptyList()
    if (strategy == "funding") require(funding.isNotEmpty()) {
        "нет данных funding для $symbol, сначала download-deriv"
    }
    if (strategy == "oi") require(oi.isNotEmpty()) {
        "нет данных open interest для $symbol, сначала download-deriv"
    }
    return DerivData(funding, oi)
}

private fun downloadDeriv(o: Map<String, String>) {
    val base = System.getenv("BYBIT_BASE_URL") ?: "https://api.bybit.com"
    val client = BybitPublicClient(base)
    val store = CsvSeriesStore(File(o["out"] ?: "market-data"))
    val days = (o["days"] ?: "1460").toLong().also { require(it > 0) { "--days должен быть больше 0" } }
    val refreshDays = o["refresh-days"]?.toLong()?.also { require(it > 0) { "--refresh-days должен быть больше 0" } }
    val now = System.currentTimeMillis()
    for (symbol in symbols(o)) {
        val fName = "${symbol}_funding"
        val fLast = store.lastTime(fName)
        // Перекрываем последние сутки, чтобы исправлять повторно опубликованные точки.
        val fStart = when {
            fLast == null -> now - days * DAY_MS
            refreshDays != null -> now - refreshDays * DAY_MS
            else -> maxOf(0L, fLast - DAY_MS)
        }
        val funding = client.fundingRange(symbol, fStart, now)
        store.append(fName, funding)
        println("$symbol funding: добавлено ${funding.size} точек (${fmt(funding.firstOrNull()?.time)} .. ${fmt(funding.lastOrNull()?.time)})")

        val oName = "${symbol}_oi4h"
        val oLast = store.lastTime(oName)
        // Перекрываем два 4h-интервала для безопасного обновления последней истории OI.
        val oStart = when {
            oLast == null -> now - days * DAY_MS
            refreshDays != null -> now - refreshDays * DAY_MS
            else -> maxOf(0L, oLast - 2L * 4L * 60L * 60L * 1000L)
        }
        val oi = client.openInterestRange(symbol, "4h", oStart, now)
        store.append(oName, oi)
        println("$symbol OI 4h: добавлено ${oi.size} точек (${fmt(oi.firstOrNull()?.time)} .. ${fmt(oi.lastOrNull()?.time)})")
    }
}

private fun walkforward(o: Map<String, String>) {
    val symbol = (o["symbol"] ?: "BTCUSDT").uppercase()
    val interval = Interval.fromCode(o["interval"] ?: "5")
    val candles = loadCandles(o, symbol, interval)
    require(candles.isNotEmpty()) { "нет данных $symbol ${interval.code}m, сначала download" }
    val trainDays = o["train-days"]?.toLong() ?: 60
    val testDays = o["test-days"]?.toLong() ?: 30
    val minTrainTrades = (o["min-train-trades"] ?: "3").toInt().also { require(it > 0) { "--min-train-trades должен быть больше 0" } }
    val costs = costsFrom(o, symbol)
    val which = o["strategy"] ?: "ema"
    val names = if (which == "all") {
        val available = Grids.names.toMutableList()
        if (interval == Interval.H4) {
            val series = CsvSeriesStore(File(o["out"] ?: "market-data"))
            if (series.load("${symbol}_funding").isNotEmpty()) available += "funding"
            if (series.load("${symbol}_oi4h").isNotEmpty()) available += "oi"
        } else {
            println("Funding и OI пропущены: для них нужен интервал 240 (4h)")
        }
        available
    } else listOf(which)

    println("$symbol ${interval.code}m, walk-forward: обучение $trainDays дн., тест $testDays дн., минимум сделок на обучении $minTrainTrades")
    println("комиссия ${costs.takerFee * 100}% за сторону, проскальзывание ${costs.slippage * 100}% за сторону")
    println("управление риском: 0,25% капитала на сделку, стоп по умолчанию 2%, без плеча, максимум 100% капитала в позиции")
    println(if (costs.funding != null) {
        "funding: учтён в P&L всех стратегий (--funding on)"
    } else {
        "funding: для Funding-стратегии будет учтён автоматически; для остальных не учитывается (включить: --funding on)"
    })

    var firstTest: Long? = null
    for (name in names) {
        val strategyDerivs = if (name in Grids.derivNames) {
            require(interval == Interval.H4) { "стратегии funding и oi считаются только на 4h (--interval 240)" }
            loadDerivs(o, symbol, name)
        } else null
        val candidates = if (strategyDerivs != null) {
            Grids.byName(name, strategyDerivs, interval.millis)
        } else Grids.byName(name)
        // Funding is both the signal source and a real cash flow for FundingFade.
        // Do not silently omit settlements from this strategy's P&L when --funding is not set.
        val strategyCosts = if (name == "funding") costs.copy(funding = strategyDerivs) else costs
        val res = WalkForward.run(candles, interval.millis, candidates, trainDays * DAY_MS, testDays * DAY_MS, WARMUP_BARS, strategyCosts, minTrainTrades = minTrainTrades)
        if (res.haltedByRisk) println("ОСТАНОВКА ПО РИСКУ: вневыборочная просадка достигла 15%; последующие окна остаются без сделок.")
        if (res.windows.isEmpty()) {
            println("Данных мало: нужно больше ${trainDays + testDays} дней")
            return
        }
        firstTest = res.windows.first().testFrom
        val st = StatsCalc.of(res.oosTrades)
        if (res.haltedByRisk) println("  ЗАЩИТА: торговля остановлена после достижения лимита просадки 15% на OOS-участке")
        val selectedWindows = res.windows.count { it.bestLabel != null }
        val activeWindows = res.windows.filter { it.testStats.trades > 0 }
        if (which == "all") {
            val pf = if (st.profitFactor.isInfinite()) "inf" else String.format(Locale.US, "%.2f", st.profitFactor)
            println("$name (${candidates.size} вариантов): вариант выбран в $selectedWindows из ${res.windows.size} окон, " +
                "реально торговали в ${activeWindows.size}, сделок ${st.trades}, " +
                "до комиссий ${pct(st.grossSum)}, комиссии -${String.format(Locale.US, "%.2f", st.feeSum * 100)}%, funding ${pct(-st.fundingSum)}, итог ${pct(st.netSum)}, PF $pf")
            println("  риск 0,25% капитала на сделку: ${pct(st.compoundedReturn)}, просадка капитала с учётом внутрисделочного движения: ${String.format(Locale.US, "%.2f", st.compoundedDrawdown * 100)}%")
            printWorstDrawdownTrade(res.oosTrades)
            val activeReturns = activeWindows.map { it.testStats.netSum }.sorted()
            val medianActive = when {
                activeReturns.isEmpty() -> 0.0
                activeReturns.size % 2 == 1 -> activeReturns[activeReturns.size / 2]
                else -> (activeReturns[activeReturns.size / 2 - 1] + activeReturns[activeReturns.size / 2]) / 2.0
            }
            val positiveActive = activeWindows.count { it.testStats.netSum > 0.0 }
            val positiveLabel = if (activeWindows.isEmpty()) "нет торговых окон" else
                "$positiveActive/${activeWindows.size} (${String.format(Locale.US, "%.1f", positiveActive * 100.0 / activeWindows.size)}%)"
            println("  прибыльных окон среди торговавших: $positiveLabel; без сделок: ${res.windows.size - activeWindows.size}; медиана активного окна: ${pct(medianActive)}")
            val frequent = res.windows.mapNotNull { it.bestLabel }
                .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3)
            if (frequent.isNotEmpty()) {
                println("  чаще выбранные параметры: " + frequent.joinToString("; ") { "${it.key} — ${it.value} раз" })
            }
        } else {
            println("Вариантов: ${candidates.size}")
            for (w in res.windows) {
                val what = w.bestLabel ?: "нет варианта с минимум $minTrainTrades сделками и положительным обучающим P&L, стоим в стороне"
                println("${fmt(w.testFrom).take(10)} .. ${fmt(w.testTo).take(10)}: $what | обучение ${pct(w.trainStats.netSum)} | тест ${pct(w.testStats.netSum)} (${w.testStats.trades} сд.)")
            }
            println("ИТОГО вне выборки (тестовые окна):")
            printStats(st)
        }
    }
    val startIdx = candles.indexOfFirst { it.openTime >= (firstTest ?: Long.MAX_VALUE) }
    if (startIdx >= 0) {
        val bh = candles.last().close / candles[startIdx].open - 1
        println("Для сравнения: buy & hold без комиссий, проскальзывания и funding: ${pct(bh)}")
    }
}
