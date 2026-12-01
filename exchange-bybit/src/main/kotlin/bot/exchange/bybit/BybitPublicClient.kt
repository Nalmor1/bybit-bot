package bot.exchange.bybit

import bot.model.Candle
import bot.model.Interval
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
        val all = ArrayList<Candle>()
        var end = toMs
        while (end > fromMs) {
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
