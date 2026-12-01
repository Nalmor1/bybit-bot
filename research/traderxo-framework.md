# TraderXO research: extracted framework and bot implementation plan

Status: **research specification only**. This records ideas supported by a public TraderXO interview transcript and defines how to test them. It does not claim that all 36 channel videos have been reviewed.

## Sources reviewed

1. TraderXO channel: https://www.youtube.com/@TraderXO
   - Public channel page currently lists about 36 videos, mostly long market-review livestreams.
2. Insilico Terminal Podcast, "Trading is a professional sport" (5 Dec 2025):
   - Video: https://www.youtube.com/watch?v=_LeSfIjVSZI
   - Transcript: https://zencastr.com/z/NsBYVQlb
   - Transcript is accessible and was reviewed for this first extraction.
3. TraderXO mentorship schedule note (30 Nov 2025):
   - https://substack.com/@traderxo/note/c-182653582
   - It identifies planned "Trading strategy" parts 1 and 2, journaling stream and 2026 trading-manual stream. The actual materials still need to be located and reviewed.

## Core principles extracted from the interview

### A. Edge is positive expectancy, not a directional prediction

The trader defines edge as positive expectancy and emphasizes responding to market conditions rather than marrying a bullish/bearish bias. A strategy must be evaluated as a repeatable process, not by isolated successful calls.

For the bot:
- Report net expectancy after fees, slippage and funding.
- Report win rate together with average win/loss and profit factor; never use win rate alone.
- Keep an explicit out-of-sample evaluation and avoid selecting parameters on the test segment.
- Track performance by instrument, volatility regime, session and setup type.

### B. Use a market-regime gate before choosing a strategy

The interview names five environments: trend, range, breakout, rotation and mean reversion. It links the regime to high-level context, structural zones, volatility, sentiment and sometimes time of day. ATR is mentioned as a way to quantify volatility.

Candidate implementation:
- Build a causal, no-lookahead regime classifier from OHLCV first.
- Candidate features: normalized ATR / ATR percentile, EMA slope and separation, rolling range efficiency, ADX or equivalent trend-strength measure, and realized volatility.
- Classify only when confidence/feature agreement is sufficient; otherwise return NO_TRADE.
- Route to strategy families only after independent validation:
  - trend -> trend continuation / EMA or TrendBreakout;
  - range/rotation -> range-edge or VWAP/volume-profile mean reversion;
  - breakout -> Donchian/structure breakout with volatility expansion;
  - uncertain / regime transition -> stand aside.
- Compare the regime-gated portfolio against each ungated strategy and a simple buy-and-hold baseline.

These are proposed machine-readable approximations, not claims that the discretionary trader gave exact indicator parameters.

### C. Define entry and execution separately

The transcript describes exact entry triggers such as level interaction, flow confirmation, structure break and repeated drives into support/resistance. It also distinguishes execution choices (market, limit, partial market plus bounded limit chase) and says they should be replayed/backtested across 20-30 examples before use.

For the bot:
- Separate setup/context, entry trigger, execution model, and risk/exit in strategy design.
- On candle-only data, model next-bar execution conservatively and include slippage.
- Do not simulate order-book-aware limit chasing or market impact without suitable trade/order-book data.
- Any execution variant must be evaluated as a separate candidate, not blended into a discretionary assumption.

### D. Stops should be statistical and volatility-aware

TraderXO criticizes arbitrary stops placed at an isolated swing high/low and discusses stops defined as a multiple or percentage of ATR so that placement can be repeated and tested. He also mentions work on a dynamic ATR trailing stop.

Candidate tests:
- ATR stop distances with a small predeclared grid (for example 1.0, 1.5, 2.0 ATR), calibrated on training data only.
- Chandelier-style / ATR trailing stop as a separate exit model.
- Compare fixed stop, ATR initial stop and ATR trailing stop under identical entry signals.
- Model gaps and OHLC intrabar ambiguity pessimistically; do not assume favourable candle path.
- Keep position risk fixed when changing stop distance; position size must be recomputed from stop distance and costs.

No stop multiple should be adopted as a production default until it survives walk-forward and cost stress tests.

### E. Dynamic risk and adding to winners

The interview discusses reducing exposure when a trade is moving against the thesis and adding in small increments when a winning trade develops, while keeping risk static through dynamic stop adjustment. It explicitly says such execution must be backtested over repeated examples first.

For the bot:
- First implement a research-only pyramiding experiment, not live order execution.
- Each add-on must be funded by a ratcheted stop / risk budget so aggregate worst-case open risk never exceeds the configured cap.
- Never add to a losing position in this experiment.
- Compare: no add-ons vs one/two pre-defined add-ons after objective favourable movement / structure confirmation.
- Include fees, slippage, partial fills and conservative stop-gap assumptions.
- Reject any design where aggregate risk can expand after an add-on.

### F. Risk management includes drawdown and no-trade filters

The trader emphasizes survival, rolling drawdown, risk per trade, reducing size when the setup is lower quality, and stepping away when fatigued or off-process. He describes a weekly target and maximum drawdown as personal examples, not universal parameters.

For the bot:
- Do not copy personal weekly targets or discretionary psychological rules as hard-coded trading parameters.
- Implement objective market no-trade filters (uncertain regime, poor liquidity, abnormal volatility, missing data, high estimated costs).
- Add rolling drawdown reporting and a hard portfolio-level risk circuit breaker.
- Distinguish a risk stop from an invalidation condition and from an execution failure.
- Keep the existing 0.25% planned risk as a test configuration only; verify realised risk including gaps, fees and slippage.

### G. Strategy research must be disciplined

The interview's 15-step outline includes: hypothesis, market condition, context, entry trigger, execution rules, risk/stop placement, backtesting, performance metrics, forward testing, minimum sample size, strategy fit, quality grading, reward structure, stress testing and maintaining a playbook.

Bot requirements:
- Record the hypothesis and exact rules for each candidate.
- Require a minimum sample size; 20-30 examples is a starting exploratory threshold, not statistical proof.
- Use walk-forward / purged chronological validation and a final untouched holdout.
- Add bootstrap / Monte Carlo trade-sequence analysis to estimate dispersion and risk of ruin.
- Maintain a versioned playbook: strategy ID, parameters, market regime, data range, sample size, costs, metrics, known failure modes and code commit.
- Never promote a strategy based on a single full-history aggregate return.

## Data gap assessment

The current repository supports OHLCV candles and derivative series for funding and open interest. The existing CI research run uses 4-hour BTCUSDT and ETHUSDT candles. The latest inspected archive ended on **2025-12-05**, which is stale relative to the current research date and must be refreshed before new conclusions.

The interview's market-preparation workflow also references market/volume profile, book depth, 24-hour volume, liquidations, news and open interest. The current candle-only backtest cannot faithfully reproduce order-flow or order-book execution.

Required data work before implementing those parts:
1. Refresh BTCUSDT and ETHUSDT candle history to the latest fully closed bar; validate gaps and duplicates.
2. Confirm funding and OI coverage and timestamp semantics; refresh and run no-lookahead tests.
3. Investigate available historical trade/aggregate-trade and liquidation data sources.
4. Start capturing order-book snapshots and trades prospectively if reliable historical depth is unavailable.
5. Store timestamps, sequence/order semantics, source and coverage metadata; never fill missing microstructure data with fabricated values.

## Proposed implementation order

1. **Data refresh and integrity**: fix stale history; audit funding/OI coverage and lookahead.
2. **Regime classifier (OHLCV-only)**: add causal features, NO_TRADE, tests and walk-forward grid.
3. **Regime-gated portfolio**: compare strategy routing against existing EMA, Breakout, TrendBreakout and Bollinger candidates.
4. **ATR stop experiments**: fixed vs initial ATR vs trailing ATR, identical entries, same risk budget.
5. **Volume-profile approximation**: only after defining the exact price-volume histogram and validation; label it as candle-derived approximation.
6. **Order-flow module**: only when timestamped trade/liquidation/depth data is available; no proxy claims.
7. **Dynamic sizing / pyramiding**: research-only, strict aggregate risk cap, pessimistic execution.
8. **Robustness**: walk-forward, final holdout, fee/slippage stress, Monte Carlo and regime breakdown.
9. **Playbook and report**: preserve rejected as well as accepted hypotheses and explain why.

## Current repository caveats discovered during this review

- PR #1 remains draft and unmerged; branch audit/backtest-integrity is separate from main.
- Latest inspected workflow run 46669895697: research job succeeded, but test job failed.
- The failed test is BacktesterIntegrityTest.unprotectedEntriesReceiveDefaultStopAndRiskBasedPositionSizing, assertion at line 77. The research results must not be presented as a fully green build.
- The research job showed OOS drawdown-stop messages, but at least one reported aggregate intratrade drawdown exceeded 15% (ETH EMA reported 26.81%). This discrepancy needs investigation before trusting the risk breaker.
- Previous headline results such as BTC +30.17% / DD 7.88% are not accepted as validated results. The latest inspected run shows materially different results under the newer intratrade drawdown logic.
- Do not merge to main, add live order execution, or claim profitability based on this research note.

## First implementation priorities

1. Resolve the failing test without weakening the assertion coverage; keep separate tests for default stop sizing and conservative intrabar drawdown.
2. Investigate why aggregate OOS intratrade drawdown can exceed the 15% circuit-breaker threshold; make the breaker and reported equity curve use the same accounting model.
3. Refresh historical data before strategy comparisons.
4. Implement the OHLCV-only regime classifier as a new experimental module behind tests and walk-forward evaluation.
5. Only then proceed to ATR exits and more data-intensive order-flow research.
