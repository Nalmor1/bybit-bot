package bot.backtest

import bot.model.Candle

enum class Side { LONG, SHORT }

internal fun validateProtectivePercents(stopPct: Double?, takePct: Double?) {
    require(stopPct == null || (stopPct.isFinite() && stopPct > 0.0 && stopPct < 1.0)) {
        "stopPct должен быть конечным и находиться между 0 и 1"
    }
    require(takePct == null || (takePct.isFinite() && takePct > 0.0)) {
        "takePct должен быть конечным и положительным"
    }
}

/** Открытая позиция. Размер условно равен 1, все результаты считаются долей от суммы входа (без плеча). */
data class Position(
    val side: Side,
    val entryPrice: Double,
    val stopPrice: Double?,
    val takePrice: Double?,
    val entryTime: Long,
    val entryIndex: Int,
)

sealed interface Action {
    data object Hold : Action

    /** Вход (или разворот, если открыта позиция в другую сторону). stopPct/takePct — доля от цены входа, например 0.004 = 0,4%. */
    data class Enter(val side: Side, val stopPct: Double? = null, val takePct: Double? = null) : Action {
        init {
            require(stopPct == null || (stopPct.isFinite() && stopPct > 0.0 && stopPct < 1.0)) { "stopPct должен быть конечным и находиться между 0 и 1" }
            require(takePct == null || (takePct.isFinite() && takePct > 0.0)) { "takePct должен быть конечным и положительным" }
        }
    }

    data object Exit : Action
}

/**
 * Стратегия видит только закрытые свечи до текущей включительно (history).
 * Решение исполняется по цене открытия СЛЕДУЮЩЕЙ свечи. Объект хранит состояние: на каждый прогон нужен новый экземпляр.
 */
interface Strategy {
    val name: String
    fun onCandle(history: List<Candle>, position: Position?): Action
}

/**
 * Издержки. Доли от суммы сделки.
 * takerFee 0.00055 = 0,055% (Bybit, USDT-фьючерсы, обычный аккаунт). slippage — на каждую рыночную сторону.
 * Тейк-профит считается лимитным: без проскальзывания, комиссия takeProfitFee (по умолчанию как у тейкера, консервативно).
 */
data class CostModel(
    val takerFee: Double = 0.00055,
    val slippage: Double = 0.0001,
    val takeProfitFee: Double = takerFee,
    /** Если задан, в сделку включается funding за время удержания (null: funding не учитывается). */
    val funding: DerivData? = null,
) {
    init {
        require(takerFee.isFinite() && takerFee in 0.0..<1.0) { "takerFee должен быть в диапазоне [0, 1)" }
        require(takeProfitFee.isFinite() && takeProfitFee in 0.0..<1.0) { "takeProfitFee должен быть в диапазоне [0, 1)" }
        require(slippage.isFinite() && slippage in 0.0..<1.0) { "slippage должен быть в диапазоне [0, 1)" }
    }
}

enum class ExitReason { STOP, TAKE, SIGNAL, END }

data class Trade(
    val side: Side,
    val entryTime: Long,
    val exitTime: Long,
    val entryPrice: Double,
    val exitPrice: Double,
    val gross: Double,
    val fees: Double,
    val net: Double,
    val reason: ExitReason,
    /** Funding, уплаченный за удержание (плюс = заплатили, минус = получили). Уже вычтен из net. */
    val funding: Double = 0.0,
)
