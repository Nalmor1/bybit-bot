package bot.backtest

import bot.model.Candle

object Backtester {
    fun run(candles: List<Candle>, strategy: Strategy, costs: CostModel = CostModel()): List<Trade> {
        val trades = ArrayList<Trade>()
        var pos: Position? = null
        var pending: Action = Action.Hold

        for (j in candles.indices) {
            val c = candles[j]

            // 1. Решение, принятое по закрытию предыдущей свечи, исполняется по открытию этой.
            val order = pending
            pending = Action.Hold
            when (order) {
                is Action.Exit -> pos?.let {
                    trades.add(close(it, c.openTime, market(c.open, it.side == Side.SHORT, costs), ExitReason.SIGNAL, costs.takerFee, costs))
                    pos = null
                }
                is Action.Enter -> {
                    val cur = pos
                    if (cur != null && cur.side != order.side) {
                        trades.add(close(cur, c.openTime, market(c.open, cur.side == Side.SHORT, costs), ExitReason.SIGNAL, costs.takerFee, costs))
                        pos = null
                    }
                    if (pos == null) pos = open(order, c, j, costs)
                }
                Action.Hold -> {}
            }

            // 2. Стоп и тейк внутри свечи.
            val cur = pos
            if (cur != null) {
                val hit = checkStopTake(cur, c, costs)
                if (hit != null) {
                    trades.add(hit)
                    pos = null
                }
            }

            // 3. Решение по закрытию свечи (видит историю только до j включительно).
            pending = strategy.onCandle(candles.subList(0, j + 1), pos)
        }

        // Остаток закрываем по последнему close, чтобы результат не терял открытую сделку.
        val last = candles.lastOrNull()
        val rest = pos
        if (last != null && rest != null) {
            trades.add(close(rest, last.openTime, market(last.close, rest.side == Side.SHORT, costs), ExitReason.END, costs.takerFee, costs))
        }
        return trades
    }

    /** Рыночная цена с проскальзыванием: покупка дороже, продажа дешевле. */
    private fun market(price: Double, buying: Boolean, costs: CostModel) =
        if (buying) price * (1 + costs.slippage) else price * (1 - costs.slippage)

    private fun open(order: Action.Enter, c: Candle, index: Int, costs: CostModel): Position {
        val long = order.side == Side.LONG
        val entry = market(c.open, buying = long, costs = costs)
        val stop = order.stopPct?.let { if (long) entry * (1 - it) else entry * (1 + it) }
        val take = order.takePct?.let { if (long) entry * (1 + it) else entry * (1 - it) }
        return Position(order.side, entry, stop, take, c.openTime, index)
    }

    /** Если в одной свече задеты и стоп, и тейк, считаем худшее: сработал стоп. Гэп через стоп исполняется по open. */
    private fun checkStopTake(pos: Position, c: Candle, costs: CostModel): Trade? {
        val long = pos.side == Side.LONG
        val stop = pos.stopPrice
        val take = pos.takePrice
        if (stop != null && (if (long) c.low <= stop else c.high >= stop)) {
            val raw = if (long) (if (c.open <= stop) c.open else stop) else (if (c.open >= stop) c.open else stop)
            val price = market(raw, buying = !long, costs = costs)
            return close(pos, c.openTime, price, ExitReason.STOP, costs.takerFee, costs)
        }
        if (take != null && (if (long) c.high >= take else c.low <= take)) {
            return close(pos, c.openTime, take, ExitReason.TAKE, costs.takeProfitFee, costs)
        }
        return null
    }

    private fun close(pos: Position, time: Long, exitPrice: Double, reason: ExitReason, exitFeeRate: Double, costs: CostModel): Trade {
        val long = pos.side == Side.LONG
        val ratio = exitPrice / pos.entryPrice
        val gross = if (long) ratio - 1 else 1 - ratio
        val fees = costs.takerFee + exitFeeRate * ratio
        // Funding начисляется в моменты 00/08/16 UTC тем, кто держит позицию. Положительная ставка: лонги платят шортам.
        // Выход по стопу/тейку случается внутри свечи уже после её открытия, поэтому момент на открытии свечи считается;
        // выход по сигналу или в конце идёт по цене открытия, на этот момент позиция уже закрыта.
        // Размер позиции для funding считаем равным размеру входа (без поправки на изменение цены).
        val intraCandle = reason == ExitReason.STOP || reason == ExitReason.TAKE
        val rates = costs.funding?.fundingSum(pos.entryTime, time, intraCandle) ?: 0.0
        val funding = if (long) rates else -rates
        return Trade(pos.side, pos.entryTime, time, pos.entryPrice, exitPrice, gross, fees, gross - fees - funding, reason, funding)
    }
}
