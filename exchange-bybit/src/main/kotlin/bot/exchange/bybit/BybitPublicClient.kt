package bot.exchange.bybit

import bot.model.Candle
import bot.model.Interval
import bot.model.TimedValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Duration

class BybitException(message: String) : RuntimeException(message)

@Serializable
private data class KlineResponse(
    val retCode: Int,
    val retMsg: String = "",
    val result: KlineResult? = null,
)

@Serializable
private data class KlineResult(val list: List<List<String>> = emptyList())

@Serializable
private data class RetHead(val retCode: Int, val retMsg: String = "")

@Serializable
private data class FundingResponse(val result: FundingResult? = null)

@Serializable
private data class FundingResult(val list: List<FundingItem> = emptyList())

@Serializable
private data class FundingItem(val fundingRate: String, val fundingRateTimestamp: String)

@Serializable
private data class OiResponse(val result: OiResult? = null)

@Serializable
private data class OiResult(val list: List<OiItem> = emptyList())

@Serializable
private data class OiItem(val openInterest: String, val timestamp: String)

/** Публичные (без ключей) рыночные данные Bybit v5, USDT Perpetual (category=linear). */
class BybitPublicClient(
    private val baseUrl: String = "https://api.bybit.com",
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(Duration.ofSeconds(20))
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    private companion object {
        /** Bybit: превышен лимит запросов (приходит с HTTP 200). */
        const val RATE_LIMIT_CODE = 10006
    }

    /** Одна страница свечей (до 1000), по возрастанию времени. */
    fun klines(
        symbol: String,
        interval: Interval,
        startMs: Long? = null,
        endMs: Long? = null,
        limit: Int = 1000,
    ): List<Candle> {
        require(symbol.matches(Regex("[A-Z0-9]{2,30}"))) { "недопустимый символ: $symbol" }
        require(limit in 1..1000) { "limit должен быть в диапазоне 1..1000" }
        require(startMs == null || startMs >= 0L) { "startMs не может быть отрицательным" }
        require(endMs == null || endMs >= 0L) { "endMs не может быть отрицательным" }
        require(startMs == null || endMs == null || startMs <= endMs) { "startMs не может быть позже endMs" }
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("v5/market/kline")
            .addQueryParameter("category", "linear")
            .addQueryParameter("symbol", symbol)
            .addQueryParameter("interval", interval.code)
            .addQueryParameter("limit", limit.toString())
            .apply {
                if (startMs != null) addQueryParameter("start", startMs.toString())
                if (endMs != null) addQueryParameter("end", endMs.toString())
            }
            .build()

        var resp = json.decodeFromString<KlineResponse>(get(url))
        var rateAttempt = 0
        while (resp.retCode == RATE_LIMIT_CODE && rateAttempt < 8) {
            rateAttempt++
            Thread.sleep(2000L * rateAttempt)
            resp = json.decodeFromString<KlineResponse>(get(url))
        }
        if (resp.retCode != 0) throw BybitException("Bybit retCode=${resp.retCode}: ${resp.retMsg}")

        return resp.result?.list.orEmpty()
            .map { r ->
                Candle(
                    openTime = r[0].toLong(),
                    open = r[1].toDouble(),
                    high = r[2].toDouble(),
                    low = r[3].toDouble(),
                    close = r[4].toDouble(),
                    volume = r[5].toDouble(),
                    turnover = r[6].toDouble(),
                )
            }
            .sortedBy { it.openTime }
    }

    /** Все свечи за диапазон [fromMs, toMs]: листает страницы назад по времени. */
    fun klinesRange(
        symbol: String,
        interval: Interval,
        fromMs: Long,
        toMs: Long,
        pauseMs: Long = 250,
    ): List<Candle> {
        require(fromMs >= 0L && toMs >= fromMs) { "диапазон свечей должен быть неотрицательным и возрастающим" }
        require(pauseMs >= 0L) { "pauseMs не может быть отрицательным" }
        val all = ArrayList<Candle>()
        var end = toMs
        while (end >= fromMs) {
            val page = klines(symbol, interval, fromMs, end, 1000)
            if (page.isEmpty()) break
            all.addAll(page)
            val oldest = page.first().openTime
            if (page.size < 1000 || oldest <= fromMs) break
            end = oldest - 1
            Thread.sleep(pauseMs)
        }
        return all.distinctBy { it.openTime }.sortedBy { it.openTime }
    }

    /** Проверка retCode с повтором при лимите запросов. Возвращает тело ответа. */
    private fun getChecked(url: HttpUrl): String {
        var attempt = 0
        while (true) {
            val body = get(url)
            val head = json.decodeFromString<RetHead>(body)
            if (head.retCode == RATE_LIMIT_CODE && attempt < 8) {
                attempt++
                Thread.sleep(2000L * attempt)
                continue
            }
            if (head.retCode != 0) throw BybitException("Bybit retCode=${head.retCode}: ${head.retMsg}")
            return body
        }
    }

    /** История funding rate за [fromMs, toMs], по возрастанию времени. Страницы по 200, листаем назад. */
    fun fundingRange(symbol: String, fromMs: Long, toMs: Long, pauseMs: Long = 250): List<TimedValue> {
        require(symbol.matches(Regex("[A-Z0-9]{2,30}"))) { "недопустимый символ: $symbol" }
        require(fromMs >= 0L && toMs >= fromMs) { "диапазон funding должен быть неотрицательным и возрастающим" }
        require(pauseMs >= 0L) { "pauseMs не может быть отрицательным" }
        val all = ArrayList<TimedValue>()
        var end = toMs
        while (end >= fromMs) {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("v5/market/funding/history")
                .addQueryParameter("category", "linear")
                .addQueryParameter("symbol", symbol)
                .addQueryParameter("startTime", fromMs.toString())
                .addQueryParameter("endTime", end.toString())
                .addQueryParameter("limit", "200")
                .build()
            val page = json.decodeFromString<FundingResponse>(getChecked(url)).result?.list.orEmpty()
                .map { TimedValue(it.fundingRateTimestamp.toLong(), it.fundingRate.toDouble()) }
            if (page.isEmpty()) break
            all.addAll(page)
            val oldest = page.minOf { it.time }
            if (page.size < 200 || oldest <= fromMs) break
            end = oldest - 1
            Thread.sleep(pauseMs)
        }
        return all.filter { it.time >= fromMs }.distinctBy { it.time }.sortedBy { it.time }
    }

    /** История open interest (интервал intervalTime: 5min, 15min, 30min, 1h, 4h, 1d) за [fromMs, toMs], по возрастанию. */
    fun openInterestRange(symbol: String, intervalTime: String, fromMs: Long, toMs: Long, pauseMs: Long = 250): List<TimedValue> {
        require(symbol.matches(Regex("[A-Z0-9]{2,30}"))) { "недопустимый символ: $symbol" }
        require(intervalTime in setOf("5min", "15min", "30min", "1h", "4h", "1d")) { "недопустимый intervalTime: $intervalTime" }
        require(fromMs >= 0L && toMs >= fromMs) { "диапазон open interest должен быть неотрицательным и возрастающим" }
        require(pauseMs >= 0L) { "pauseMs не может быть отрицательным" }
        val all = ArrayList<TimedValue>()
        var end = toMs
        while (end >= fromMs) {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("v5/market/open-interest")
                .addQueryParameter("category", "linear")
                .addQueryParameter("symbol", symbol)
                .addQueryParameter("intervalTime", intervalTime)
                .addQueryParameter("startTime", fromMs.toString())
                .addQueryParameter("endTime", end.toString())
                .addQueryParameter("limit", "200")
                .build()
            val page = json.decodeFromString<OiResponse>(getChecked(url)).result?.list.orEmpty()
                .map { TimedValue(it.timestamp.toLong(), it.openInterest.toDouble()) }
            if (page.isEmpty()) break
            all.addAll(page)
            val oldest = page.minOf { it.time }
            if (page.size < 200 || oldest <= fromMs) break
            end = oldest - 1
            Thread.sleep(pauseMs)
        }
        return all.filter { it.time >= fromMs }.distinctBy { it.time }.sortedBy { it.time }
    }

    private fun get(url: HttpUrl): String {
        var lastError: Exception? = null
        for (attempt in 0 until 5) {
            try {
                val request = Request.Builder().url(url).build()
                val body: String? = http.newCall(request).execute().use { r ->
                    when {
                        r.isSuccessful -> r.body?.string() ?: ""
                        r.code == 429 || r.code >= 500 -> {
                            lastError = BybitException("HTTP ${r.code}")
                            null
                        }
                        else -> throw BybitException("HTTP ${r.code}")
                    }
                }
                if (body != null) return body
            } catch (e: IOException) {
                lastError = e
            }
            Thread.sleep(500L * (1L shl attempt))
        }
        throw BybitException("Не удалось получить данные после 5 попыток: ${lastError?.message}")
    }
}
