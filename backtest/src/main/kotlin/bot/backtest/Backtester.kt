package bot.backtest

import bot.model.Candle

object Backtester {
    /**
     * tradeFrom allows indicator warmup without allowing positions or orders before the OOS boundary.
     * The strategy still receives warmup candles and its final warmup signal can execute at tradeFrom.
     */
    fun run(
        candles: List<Candle>,
        strategy: Strategy,
        costs: CostModel = CostModel(),
        tradeFrom: Long? = null,
        barMillis: Long = 0L,
        risk: RiskConfig = RiskConfig(),
    ): List<Trade> {
        require(barMillis > 0L) { "barMillis должен быть положительным: он нужен для точного времени закрытия и funding" }
        require(candles.zipWithNext().all { (a, b) -> b.openTime > a.openTime }) {
            "свечи должны быть строго отсортированы по openTime без дубликатов"
        }
        val trades = ArrayList<Trade>()
        var pos: Position? = null
        var pending: Action = Action.Hold

        for (j in candles.indices) {
            val c = candles[j]
            if (tradeFrom != null && c.openTime < tradeFrom) {
                // Warmup: update strategy state only. Never execute orders or hold a position.
                pending = strategy.onCandle(candles.subList(0, j + 1), null)
                continue
            }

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
                    if (pos == null) pos = open(order, c, j, costs, risk)
                }
                Action.Hold -> {}
            }

            val cur = pos
            if (cur != null) {
                updateAdverseExcursion(cur, c)
                val hit = checkStopTake(cur, c, costs)
                if (hit != null) {
                    trades.add(hit)
                    pos = null
                }
            }
            pending = strategy.onCandle(candles.subList(0, j + 1), pos)
        }

        val last = candles.lastOrNull()
        val rest = pos
        if (last != null && rest != null) {
            val closeTime = last.openTime + barMillis
            trades.add(close(rest, closeTime, market(last.close, rest.side == Side.SHORT, costs), ExitReason.END, costs.takerFee, costs))
        }
        return trades
    }

    private fun market(price: Double, buying: Boolean, costs: CostModel) =
        if (buying) price * (1 + costs.slippage) else price * (1 - costs.slippage)

    private fun open(order: Action.Enter, c: Candle, index: Int, costs: CostModel, risk: RiskConfig): Position {
        val long = order.side == Side.LONG
        val entry = market(c.open, buying = long, costs = costs)
        // Every position receives a protective stop, even if a strategy did not specify one.
        val effectiveStopPct = order.stopPct ?: risk.defaultStopPct
        val stop = if (long) entry * (1 - effectiveStopPct) else entry * (1 + effectiveStopPct)
        val take = order.takePct?.let { if (long) entry * (1 + it) else entry * (1 - it) }
        // Size from worst-case stop distance plus conservative round-trip fees and slippage.
        val estimatedLoss = effectiveStopPct + 2.0 * costs.takerFee + 2.0 * costs.slippage
        val capitalFraction = minOf(risk.maxPositionFraction, risk.riskPerTrade / estimatedLoss)
        return Position(order.side, entry, stop, take, c.openTime, index, capitalFraction)
    }

    private fun updateAdverseExcursion(pos: Position, c: Candle) {
        val long = pos.side == Side.LONG
        val stop = pos.stopPrice
        val adversePrice = if (long) {
            if (stop != null && c.open <= stop) c.open else if (stop != null) maxOf(c.low, stop) else c.low
        } else {
            if (stop != null && c.open >= stop) c.open else if (stop != null) minOf(c.high, stop) else c.high
        }
        val adverse = if (long) 1.0 - adversePrice / pos.entryPrice else adversePrice / pos.entryPrice - 1.0
        pos.maxAdverseExcursion = maxOf(pos.maxAdverseExcursion, adverse.coerceAtLeast(0.0))

        val favorablePrice = if (long) c.high else c.low
        val favorable = if (long) favorablePrice / pos.entryPrice - 1.0 else 1.0 - favorablePrice / pos.entryPrice
        pos.maxFavorableExcursion = maxOf(pos.maxFavorableExcursion, favorable.coerceAtLeast(0.0))
    }

    /** If stop and take are both touched in one candle, assume the adverse stop executes. */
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
        // Funding events are charged in (entry, exit] for intrabar exits and END,
        // but in (entry, exit) for signal exits executed at the candle open.
        val inclusive = reason == ExitReason.STOP || reason == ExitReason.TAKE || reason == ExitReason.END
        val rates = costs.funding?.fundingSum(pos.entryTime, time, inclusive) ?: 0.0
        val funding = if (long) rates else -rates
        return Trade(
            pos.side, pos.entryTime, time, pos.entryPrice, exitPrice, gross, fees,
            gross - fees - funding, reason, funding, pos.capitalFraction, pos.maxAdverseExcursion,
            pos.maxFavorableExcursion
        )
    }
}
