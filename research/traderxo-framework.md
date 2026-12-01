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


## Deeper transcript extraction (reviewed transcript sections)

The transcript was reviewed beyond the introductory summary. The following details are explicitly stated by TraderXO and should shape the research design:

### 1. Six-pillar process, not a standalone indicator strategy

The conversation repeatedly frames performance as a complete process: understanding oneself, psychology/mindset, routine and goal setting, risk management, technical proficiency, strategy testing, trade execution and iterative journaling. The exact grouping varies in the discussion, but the core point is that technical signals alone are insufficient.

Bot translation:
- The automated system cannot model human fatigue or emotional discipline as if it were a market signal.
- It can model objective equivalents: data-quality gate, volatility/liquidity gate, market-regime gate, setup checklist, risk gate and post-trade journal.
- Every simulated trade should retain a machine-readable reason for entry, exit, rejection or skipped trade.
- Add a strategy playbook and review report so that performance can be evaluated as a process.

### 2. Expectancy and asymmetry

TraderXO defines edge through positive expectancy, combining win rate, average win and average loss. He notes that a relatively small subset of the best trades may account for a large share of yearly performance.

Bot translation:
- Add expectancy in R-multiples as well as account-return units.
- Report median trade, mean trade, win/loss ratio, profit factor, tail losses and contribution from the top 10% of trades.
- Run a sensitivity test excluding the best 1%, 5% and 10% of trades. If the system collapses without a few outliers, disclose that concentration.
- Avoid rejecting a low-win-rate strategy solely on win rate; evaluate expectancy and drawdown together.
- Do not use the trader's personal weekly target or drawdown figures as bot parameters.

### 3. Risk reduction during adverse movement

The interview gives an example of reducing exposure when price moves against the intended level, rather than automatically allowing the original full risk to be lost. It also emphasizes that risk management is broader than notional size.

Bot translation:
- Add a separate experimental early-risk-reduction exit, with objective triggers defined before testing (e.g. failure to reclaim a level within N bars, adverse volatility expansion, or setup invalidation).
- Compare it to the unchanged baseline exit on identical signals.
- Account for extra fees and slippage from partial reductions.
- Never allow this mechanism to widen the original stop or increase total risk.
- Keep this distinct from the existing protective stop and portfolio circuit breaker.

### 4. Dynamic sizing and adding to winners

The transcript describes dynamic position size, reducing exposure against the position and adding to winners. It does not provide a complete universal mechanical formula.

Bot translation:
- Do not infer a precise add-on rule from a verbal example.
- Create explicit candidate rules and label them as our hypotheses, not TraderXO's exact rules.
- Enforce a portfolio risk budget after every add-on, using stop distance and transaction costs.
- No averaging down. Test add-ons only after favourable movement and a confirmed continuation trigger.
- Include a no-add baseline and report whether incremental return compensates for added costs and tail risk.

### 5. Strategy filters should be derived from a defined strategy

TraderXO explains that a scanner/filter is useful when it is built around a known strategy, not when it simply chases momentum or unusual volume without a hypothesis.

Bot translation:
- Each strategy candidate must define a formal setup and trigger first.
- Only then build a scanner from its conditions.
- Record why a signal passed or failed each filter.
- Treat relative-volume or volatility alerts as attention flags, not automatic entries.

### 6. Market context and situational awareness

The transcript mentions market profile, flow, book depth, 24-hour volume, liquidations, news and open interest as context to review before execution. It also names trend, range, breakout, rotation and mean-reversion environments, and mentions ATR for volatility awareness.

Bot translation:
- OHLCV-only regime detection is a first-stage approximation, not a complete reproduction of his discretionary process.
- Volume profile derived from OHLCV candles must be explicitly labelled approximate because candle volume cannot reveal the true distribution of traded volume at each price.
- Order flow, book depth and liquidation analysis require suitable timestamped historical trades, order-book updates and liquidation events.
- Do not use current/future funding, OI or news values in historical decisions; verify event timestamps and availability at each decision time.

### 7. A strategy must be explainable and repeatable

TraderXO says a strategy should be explainable in a few minutes, with repeatable patterns and a clear process. He also discusses maintaining a playbook and journaling.

Bot translation:
- Every candidate needs a concise rule card: hypothesis, eligible regime, setup, trigger, invalidation, stop, exit, sizing, execution assumptions and no-trade conditions.
- A candidate that cannot be specified without discretionary hindsight is not ready for automated backtesting.
- Preserve the exact data range, parameter set, code commit and cost model for every run.

## Transcript-derived implementation acceptance criteria

A proposed strategy or filter is not eligible for promotion unless:
1. Its rules can be stated without hindsight and are implemented causally.
2. It passes unit tests for boundary conditions and lookahead leakage.
3. It has a sufficiently large sample; small samples are marked exploratory.
4. It has positive net expectancy after realistic costs on out-of-sample data.
5. It survives increased fee/slippage assumptions and reasonable parameter perturbations.
6. Its returns are not dependent on a handful of exceptional trades.
7. Its drawdown, tail loss and time-under-water are acceptable under a predeclared risk policy.
8. It is compared with the same base strategy without the new filter/exit, so the incremental value is measurable.

## Source citation for this deeper extraction

The transcript's table of contents and full text are available here:
- https://zencastr.com/z/NsBYVQlb
- Key segments: risk management and drawdown around 00:58; dynamic risk and adding to winners around 01:07; strategy creation and volatility regimes around 01:21.


## Additional research: Kieran Duff systematic portfolio discussion (1 Oct 2026)

Source: Insilico Terminal Podcast, "Kieran Duff on building a one-person systematic trading desk"
- Transcript: https://zencastr.com/z/dnt1kSOY
- The host explicitly says Kieran was recommended by TraderXO and that the earlier TraderXO episode was influential; this is a related guest discussion, **not** a TraderXO-authored strategy specification.
- The public TraderXO channel catalog also lists a 29 June 2026 two-hour livestream, "Systematic Trading - With Guest Kieran Duff", whose description covers systematic vs discretionary trading, strategy testing, risk/position sizing, market regimes and common systematisation mistakes: https://www.youtube.com/watch?v=OwVETU00Pks
- The YouTube livestream itself was not independently transcribed in this review. Do not treat the podcast transcript as a transcript of that livestream.

### Kieran Duff's explicit operational practices (guest material, not TraderXO rules)

1. **Portfolio governance above individual strategies.** Each strategy submits a proposed trade to a portfolio-level governor. The governor checks asset exposure, existing same-direction exposure, available risk and whether trading is permitted. This is designed to prevent multiple individually acceptable strategies from stacking the same hidden risk.
2. **Correlation and concentration controls.** He describes per-asset size limits and bidirectional limits: if the portfolio is already long an asset, another strategy's additional long signal may be rejected as duplicate exposure rather than counted as new independent alpha.
3. **Daily loss lockout as a testable policy.** He describes a one-loss-per-day rule based on his own live performance analysis. It reduced raw performance but materially reduced volatility in his tests. This is a personal system rule, not a universal rule and not something to copy blindly.
4. **Live incubator before promotion.** New strategies run for at least three months on live data in a separate portfolio before possible promotion. He compares actual fills with backtest assumptions and checks code behaviour. This is a stronger validation stage than simply running another historical backtest.
5. **Execution vetoes.** Before sending an order, the governor checks dynamic spread against a rolling recent baseline, a hard maximum spread, and estimated slippage. If conditions are abnormal, it rejects the trade rather than entering and hoping to exit later.
6. **Regime decay monitoring.** He describes a USDJPY breakout strategy that became temporarily untradable during intervention-driven downside wicks. He reduced risk and disabled a second entry rather than assuming a historically strong strategy would remain robust.
7. **Capacity is part of strategy validity.** A profitable backtest can still be unusable if the strategy trades at illiquid times or cannot accept realistic size. Execution capacity, market liquidity, holding period and slippage relative to stop distance matter.
8. **Data-first research.** He warns against deciding a strategy must work and then changing the sample/parameters to prove it. Instead, inspect variables/data first and build a hypothesis from what is observed. A strategy that has no capacity should be rejected even if its backtest looks excellent.

### Concrete bot architecture implications

These ideas are highly relevant to our project, but must be implemented as candidate controls and validated against our Bybit data and execution model:

- **PortfolioGovernor (research/simulation first):** a single pre-trade decision layer called by every strategy. Inputs: proposed instrument, side, notional, stop distance, estimated fees/slippage, current positions, pending orders, realised day PnL and portfolio equity. Output: ALLOW / REDUCE / REJECT plus machine-readable reason.
- **Exposure aggregation:** cap total notional and stop-risk per symbol; optionally cap correlated clusters (BTC/ETH and other empirically correlated assets) only after defining a causal correlation estimator and conservative fallback. Same-direction signals should aggregate into one exposure budget rather than silently multiply risk.
- **Daily stop experiment:** compare baseline with one-loss lockout and alternative daily loss thresholds on identical chronological folds. Report return, volatility, max DD, missed recovery days and trade count. Do not hard-code Kieran's rule as a default.
- **Execution gate:** if reliable historical spread/depth data is absent, mark execution checks as unavailable and use explicit conservative cost stress; do not pretend OHLCV can validate live spread/slippage. Prospectively log bid/ask, spread, expected vs actual fill, slippage and rejection reason.
- **Incubator:** after historical tests pass, run paper/shadow trading on live market data for a predeclared period and sample size. Compare signals, fills, fees, funding and risk against the backtest before any real-money discussion.
- **Strategy decay:** monitor rolling expectancy, stop frequency, adverse excursion, volatility regime and deviation between expected and observed costs. Any disable/de-risk policy must be predeclared and tested to avoid reactive overfitting.
- **Capacity tests:** stress different order sizes and liquidity conditions; estimate impact and reject strategy variants that only work at unrealistic sizes.

### New priority order (updated)

1. Fix the existing failing test and reconcile the OOS drawdown circuit breaker with reported equity/drawdown accounting.
2. Refresh stale candle/funding/OI data and validate timestamps, gaps and duplicates.
3. Add a portfolio-level governor in simulation: symbol exposure cap, aggregate stop-risk cap, same-direction duplicate exposure guard and daily-loss policy as separately switchable experiments.
4. Add causal execution-cost gates only when the necessary data exists; otherwise apply conservative cost stress and clearly label the limitation.
5. Implement and compare the OHLCV regime classifier and ATR exits; do not allow either to bypass the portfolio governor.
6. Establish a paper/shadow incubator with a fixed observation window before considering any real trading.
7. Add capacity and portfolio correlation stress tests; retain NO_TRADE as a valid outcome.

### Important interpretation boundary

The 1-loss/day rule, three-month incubator, asset limits, dynamic spread checks and example drawdown figures above are Kieran Duff's descriptions of his own portfolio. They are **not** asserted to be TraderXO's exact rules, and his reported performance figures are not evidence about our bot. We should test the general design principles, not copy personal parameters.


## Refined checklist from the full TraderXO transcript

The transcript's 15-principle segment is more specific than a generic "backtest a strategy" instruction. The sequence below follows the speaker's own order where recoverable from the transcript:

1. Define the core hypothesis: why should the market behave in a particular way under particular conditions?
2. Identify the market condition / environment in which the hypothesis is expected to work.
3. Define the context and recurring inefficiency; distinguish a reasoned setup from a guess based only on a chart label or zone.
4. Define the execution trigger: what observable change in price/flow/positioning justifies acting now?
5. Define the execution method and review its variants; execution is part of the strategy, not an afterthought.
6. Define risk and stop placement quantitatively. TraderXO specifically criticizes arbitrary swing-high/low stops and gives an ATR-based example as a repeatable, testable alternative.
7. Backtest with discipline; he explicitly warns not to curve-fit or override signals after seeing the results, and mentions Monte Carlo simulation of trade sequences.
8. Measure performance, especially expectancy and what the sample actually does before a chosen target. Do not assume a nominal 3R target is optimal if the observed path often reverses earlier.
9. Forward-test in real time / simulated conditions after historical testing.
10. Establish a minimum sample size. He gives 20-30 occurrences as an initial minimum, including execution examples, not as proof of statistical significance.
11. Evaluate strategy fit: instrument, session/time window, timeframe and practical operating constraints.
12. Grade setup quality (high / medium / low) and define how risk changes with the grade; for automation this must be an objective, predeclared rule, not a subjective hindsight label.
13. Understand reward structure: frequent small wins, occasional large winners, or asymmetric payoff; evaluate the actual distribution.
14. Stress-test across volatility shifts and market environments. He gives the example of a mean-reversion idea becoming inappropriate when the market changes into a trend regime.
15. Build and maintain a living playbook that links strategy rules, examples, trade IDs, screenshots/records and review notes.

### Specific additions to our test/report design

- For each entry candidate, separately test context, setup, trigger, execution and exit. A signal can be good while its execution model is poor.
- For range-edge / mean-reversion strategies, test partial profit-taking at empirically supported intermediate levels (e.g. first vs second VWAP deviation) rather than imposing a fixed distant target. These are candidate tests, not prescribed parameters.
- Add an execution-quality field to every trade: planned trigger, actual fill, slippage, spread if known, and whether the entry was early/late relative to the rule.
- Keep a minimum sample threshold as a warning gate, not a pass/fail proof. Report confidence intervals and bootstrap distributions; 20-30 occurrences are exploratory only.
- Make regime-specific performance mandatory. A strategy that performs in a range but loses in a trend must either be gated, redesigned, or explicitly accepted as a portfolio diversifier with a capped risk budget.
- Use setup grades only when computed from observable features with no future data. Test whether graded sizing improves risk-adjusted results versus constant risk.
- Keep the 15 principles as a research checklist; do not pretend that all fifteen are already implemented in the current bot.

Source: full TraderXO transcript, especially execution / risk / ATR around 00:40-00:48, risk and drawdown around 01:12-01:15, dynamic sizing around 01:16-01:19, and strategy creation principles around 01:21-01:34: https://zencastr.com/z/NsBYVQlb


## Drawdown-breaker interpretation correction (1 Dec 2026)

A closer code review changes the interpretation of the earlier OOS drawdown discrepancy:

- `WalkForward` checks the OOS drawdown after each completed trade and deliberately retains the trade that breaches the limit before halting later trades.
- A stop is not a guaranteed loss cap if a candle opens beyond the stop. `Backtester.updateAdverseExcursion` uses the opening price when the open has already crossed the stop; `checkStopTake` likewise models execution at the worse opening price. This can make the realised loss much larger than the risk estimate based on nominal stop distance.
- Therefore, an aggregate OOS drawdown above 15% can be a real gap-through-stop overshoot, not necessarily a mismatch between the breaker and report. The reported ETH EMA 26.81% result is not yet attributed to a specific cause; the breaching trade(s) must be identified before concluding.

Required diagnostic work:
1. Record the exact trade that trips the OOS breaker: symbol, strategy, entry/exit timestamps, side, stop price, exit price, stop gap in %, capital fraction, MAE/MFE, fees/funding and pre/post-trade equity.
2. Report how much of the overshoot came from the breaching trade versus drawdown already accumulated before it.
3. Add a gap-through-stop metric and tests for both long and short positions opening beyond the stop.
4. Distinguish the configured drawdown threshold from the realised maximum drawdown after execution slippage/gaps. Do not describe a 15% breaker as a hard maximum-loss guarantee.
5. Consider a conservative portfolio emergency policy, but do not assume any software rule can guarantee a fixed loss cap through exchange outages, discontinuous markets or unavailable liquidity.

This is a risk-model limitation to measure and communicate, not something to "fix" by suppressing the observed drawdown.


## CI research run findings — 1 Dec 2026

Run: https://github.com/Nalmor1/bybit-bot/actions/runs/46698274511

### Data provenance and freshness limitation

The research job imported the public mirror `mestoness/btc-eth-candles-history`, not fresh candles from the Bybit API. The imported data passed structural integrity checks (zero gaps, duplicates, out-of-order rows, malformed candles, unaligned timestamps and unfinished candles), but it is stale:
- BTCUSDT 4h: 12,489 candles, 2020-03-25 08:00 UTC through 2025-12-05 16:00 UTC.
- ETHUSDT 4h: 10,361 candles, 2021-03-15 00:00 UTC through 2025-12-05 16:00 UTC.
- As of this run (2026-12-01), both series stop almost a year before the run date.
- The 2,100-day coverage check also reported ETH had only 1,726 days, short by 274 days. The check emitted a warning but the workflow continued.
- Funding and open-interest series were not imported. The run log explicitly reports funding as -0.00%; the price-strategy PnL does not include funding cashflows.

Thus "data quality passed" means structural integrity of the available archive, **not** freshness or complete requested history. These results are exploratory only and must be rerun after obtaining recent Bybit-native data.

### Observed walk-forward results

All runs used 4h candles, 120-day training windows, 60-day test windows, minimum 3 training trades, risk sizing target 0.25% equity per trade, and the OOS drawdown stop set to 15%. Returns below are the CLI's risk-weighted net PnL; DD is the reported compounded equity drawdown including intratrade excursions.

| Market / scenario | EMA | Breakout | TrendBreakout | Bollinger |
|---|---:|---:|---:|---:|
| BTC, 1,460d, fee 0.055%/side, slip 0.01%/side | +6.96% / DD 15.92% | +17.63% / 19.00% | +20.66% / 19.00% | -3.03% / 9.27% |
| BTC, 1,460d, fee 0.10%/side, slip 0.02%/side | -8.50% / 15.02% | +12.77% / 15.77% | +15.88% / 15.77% | -5.18% / 7.85% |
| BTC, 1,460d, fee 0.10%/side, slip 0.05%/side | -0.40% / 12.56% | +18.25% / 22.56% | +36.62% / 22.56% | -4.09% / 6.88% |
| BTC, 2,100d, default costs | +5.55% / 15.21% | +30.51% / 14.75% | +26.69% / 14.75% | -13.90% / 15.13% |
| ETH, 1,460d, default costs | +18.42% / 26.81% | -4.03% / 15.13% | +14.16% / 14.12% | -9.59% / 15.13% |
| ETH, 1,460d, fee 0.10%/side, slip 0.02%/side | +9.06% / 23.30% | +3.35% / 8.91% | -4.77% / 12.17% | -15.97% / 15.08% |

These are not comparable to one another as a clean leaderboard: BTC's 2,100-day run uses a longer period than the 1,460-day runs; cost scenarios intentionally differ; and the sample ends in December 2025. Buy-and-hold comparisons were BTC +95.79% over the 1,460-day slice, BTC +844.56% over the longer archive, and ETH -12.01% over the 1,460-day slice, all before fees/slippage/funding.

### Interpretation

- Bollinger is negative in every reported scenario and is not a promotion candidate in its current form.
- EMA's ETH drawdown (26.81%, rising to 23.30% under higher costs) is materially beyond the nominal 15% OOS breaker.
- Breakout and TrendBreakout have attractive historical return/PF snapshots in some BTC runs, but several have only 27–34 trades and five active windows; this is far too little evidence for promotion.
- TrendBreakout's long BTC result is +26.69% with 14.75% DD, but the result is from stale data, excludes funding, and has not passed independent recent holdout or shadow execution.
- Median active-window returns are often negative even when cumulative returns are positive. Reported cumulative performance is concentrated in a small number of windows and needs concentration analysis.
- Do not use any of these results as evidence of a live trading edge or as a basis for real-money orders.

### Drawdown breaker and gap risk

The code path is now understood more precisely: both `WalkForward` and `StatsCalc` track intratrade favorable and adverse equity excursions. The OOS breaker retains the trade that crosses the threshold, then halts later windows. If one trade gaps through its stop, the loss can be much larger than the risk estimate; the breaker cannot retroactively cap it. This is a genuine execution-risk overshoot, not proof by itself of a bookkeeping bug.

A new deterministic test is being added for an OOS long position that gaps from 100 to 80 through a 2% stop: the breaker must halt subsequent trading, while the realised drawdown is allowed to exceed the configured threshold. The CLI is also being extended to print the trade responsible for the worst drawdown, so the historical ETH overshoot can be traced to its actual entry/exit timestamps, prices and excursions.

### Required next actions

1. Confirm the new gap-through-stop test and diagnostic CLI output pass CI.
2. Use the diagnostic to identify the exact ETH EMA trade responsible for the 26.81% reported drawdown.
3. Replace or supplement the stale mirror with a verifiably fresh Bybit-native data source; reject research runs whose latest candle is stale or whose requested date coverage is incomplete.
4. Add funding history and model funding cashflows for all strategies, not only FundingFade.
5. Re-run all scenarios on aligned date ranges, with cost/funding stress and enough observations; add trade concentration and per-window distribution reports.
6. Only after these steps, decide whether to test regime filters, ATR stops or portfolio-level exposure controls.


### Candidate replacement data source discovered (not yet integrated)

A potentially better public source is Hugging Face dataset `rogerdehe/klines-bybit`:
- Dataset card: https://huggingface.co/datasets/rogerdehe/klines-bybit
- 4h directory: https://huggingface.co/datasets/rogerdehe/klines-bybit/tree/main/futures/4h
- Dataset card states it contains Bybit USDT perpetual OHLCV in Parquet, with UTC timestamps and OHLCV columns; the repository was actively updated in late November 2026.
- It also advertises mark-price and funding-rate series for many instruments, potentially addressing the missing funding context.
- It is explicitly marked "under construction"; the 4h directory shown publicly contains 200 series, and coverage varies by pair. BTC and ETH file availability, exact date coverage, gaps, and funding-series coverage must be verified before switching the CI source.
- License is stated as MIT, but dataset contents remain third-party data and should be validated against Bybit's official public data.

This is a candidate for investigation, not an approved source or a source already used by the bot. Do not remove the existing mirror or weaken the freshness gate until BTC/ETH files are downloaded and independently checked.


## Derivatives data access investigation — 1 Dec 2026

### Bybit API 403 diagnosis

The latest derivatives CI job (run 46701757547, research job 142836910504) completed the build and candle refresh successfully, then failed immediately at the derivatives download with `HTTP 403`. The workflow was configured with `BYBIT_BASE_URL=https://api.bybit.eu`.

The official Bybit V5 integration guide now explicitly says:
- EEA users should use `https://api.bybit.eu`.
- The EU API currently supports only the "Connect to Third-Party Applications" feature for API broker users.
- The global guide also warns that requests from US and Mainland China IP addresses are restricted and return HTTP 403.

Sources:
- https://bybit-exchange.github.io/docs/v5/guide
- https://bybit-exchange.github.io/docs/v5/market/history-fund-rate
- https://bybit-exchange.github.io/docs/v5/market/open-interest

Interpretation: the 403 is consistent with a regional/API-access restriction, not a Kotlin parsing or pagination failure. We have not proved the exact network-side cause (runner egress region, EU API entitlement, or CloudFront policy), so do not claim a definitive root cause. Do not solve this by blindly switching an EEA user to the global host; that may violate the account's regional endpoint requirements.

The official endpoint documentation confirms:
- Funding history is queried from `/v5/market/funding/history`, with up to 200 rows per request. Passing only `startTime` is invalid; the current client correctly passes both `startTime` and `endTime`.
- Open interest is queried from `/v5/market/open-interest`, with interval values including `1h` and `4h`, up to 200 rows per request, and supports cursor pagination. The current client paginates by moving `endTime` backwards; this should be tested against real responses before treating full coverage as guaranteed.

### Alternative research archives located (not yet approved)

1. **Bybit funding archive:** the third-party Hugging Face dataset `rogerdehe/klines-bybit` documents separate 8h funding-rate Parquet files, e.g. `futures/8h/BTC_USDT_USDT-funding_rate.parquet`. It is MIT-licensed according to its dataset card, but marked under construction and carries no warranty of completeness/accuracy. Exact BTC/ETH files, schema, timestamp convention and full date coverage still need direct verification.
   - https://huggingface.co/datasets/rogerdehe/klines-bybit
   - https://huggingface.co/datasets/rogerdehe/klines-bybit/blob/main/README.md

2. **Bybit OI archive:** the public GitHub project `PietroC21/Crypto-PerpetualFutures` contains BTC and ETH Bybit OI Parquet files and documents that its author collected hourly OI from the Bybit public endpoint. The checked-in files are named `data/BTC/open_interest/BTCUSDT.parquet` and `data/ETH/open_interest/ETHUSDT.parquet`; related Bybit price files are also present. The README says the Bybit OI history starts around Dec 2020, but the committed files shown in the tree are dated through 2026-03-07. This is a third-party snapshot, not an official Bybit archive, and it is stale for current-data use.
   - https://github.com/PietroC21/Crypto-PerpetualFutures
   - https://github.com/PietroC21/Crypto-PerpetualFutures/blob/main/data-fetching.md
   - https://github.com/PietroC21/Crypto-PerpetualFutures/blob/main/src/fetch_bybit_oi.py

3. **CryptoHFTData Bybit OI:** advertises hourly Bybit OI files from 2025-06-28 onward, with a free API key for bulk access and a rate-limited no-key sample. It cannot replace the multi-year history needed for the current walk-forward test, and it introduces an external-provider dependency.
   - https://www.cryptohftdata.com/datasets/bybit-open-interest-data

### Decision

- Keep the working, validated 4h OHLCV source and its freshness/coverage gates.
- Do not silently substitute Binance funding or another exchange's OI into a Bybit strategy backtest.
- Do not report the failed derivative job as a failed price-data/test build: unit tests and candle-data steps passed; only the derivative download failed and dependent research steps were skipped.
- Next: directly verify the Hugging Face Bybit funding Parquet schemas and coverage; independently validate the third-party Bybit OI files (timestamps, gaps, units, source provenance and end date). Only then add them as explicitly labelled research archives. For current OI, use a permitted regional data source or prospective collection; never fabricate or forward-fill across long gaps.


## Fresh-data walk-forward results and runner-region finding — 1 Dec 2026

CI run: https://github.com/Nalmor1/bybit-bot/actions/runs/46704838499  
Tested PR head: `b36847ebe8074543a20a60116aced4049bbf52c8` (GitHub's PR merge checkout). Both the deterministic test/build job and the end-to-end research job completed successfully. This confirms compilation, tests (including the closed-trade drawdown and stop-gap tests), fresh candle import, validation and price-only walk-forward commands. It does **not** validate derivative-data ingestion because that step was blocked.

### Confirmed runner region and Bybit 403

The research job log explicitly reports AWS region `us-west-2` (US West / Oregon) and then the Bybit derivatives request returns HTTP 403 while using `https://api.bybit.eu`. This directly confirms that this particular GitHub-hosted runner executes in a US AWS region and strongly supports the hypothesis that its egress IP is subject to Bybit's US-region restrictions. The log does not expose the exact public egress IP or prove the precise CloudFront/API rejection rule, so retain that distinction. Do not switch an EEA account to the global API host as a workaround. Better options are a permitted EEA-based runner/data collector or validated third-party archives.

### Candle archive imported and validated

- BTCUSDT 4h: 14,646 rows, 2020-03-25 08:00 UTC through 2026-11-30 04:00 UTC; span 2,440.8 days; latest candle age 1.6 days at run time.
- ETHUSDT 4h: 12,518 rows, 2021-03-15 00:00 UTC through 2026-11-30 04:00 UTC; span 2,086.2 days; latest candle age 1.6 days.
- Both structural, freshness and minimum-coverage checks passed.
- Source is still the third-party Hugging Face Bybit archive, not an official exchange export. Quote turnover remains approximated as volume × close.

### Price-only walk-forward results

All results below are net of the configured trading fees and slippage, but have **no funding cashflows** because the derivatives download returned 403. Position sizing target is 0.25% equity risk per trade; windows are 120-day train / 60-day test. Drawdown is realised closed-trade compounded equity DD, not intrabar MAE/MFE path DD.

| Scenario | EMA | Breakout | TrendBreakout | Bollinger |
|---|---:|---:|---:|---:|
| BTC, 1,460d, default costs | -8.54% / DD 15.02% | +26.51% / 12.52% | +38.52% / 6.25% | -8.55% / 10.93% |
| BTC, 1,460d, fee 0.10%/side, slip 0.02%/side | -11.59% / 13.38% | +4.14% / 15.17% | +25.19% / 7.63% | -8.95% / 10.25% |
| BTC, 1,460d, fee 0.10%/side, slip 0.05%/side | -14.30% / 15.00% | +2.38% / 14.42% | +14.38% / 12.22% | -8.28% / 9.18% |
| BTC, 2,100d, default costs | -7.60% / 15.11% | +21.91% / 13.41% | +11.01% / 11.30% | -11.86% / 15.03% |
| ETH, 1,460d, default costs | +24.00% / 14.28% | +5.21% / 8.06% | -10.88% / 12.42% | -15.11% / 15.11% |
| ETH, 1,460d, fee 0.10%/side, slip 0.02%/side | +15.88% / 13.24% | +5.89% / 8.12% | -11.05% / 12.64% | -14.28% / 15.00% |

Returns/DD are family-level results after rolling parameter selection, not fixed-parameter strategy results. The 1,460-day BTC and ETH samples and the 2,100-day BTC sample are different windows; do not compare them as if they were identical samples.

### Interpretation — exploratory, not promotion

- BTC TrendBreakout is the strongest candidate in the four-year BTC sample: +38.52% net at default costs, PF 2.23, 141 trades and 6.25% realised DD. It remains positive under the higher-cost (+25.19%) and stress-cost (+14.38%) runs, but it falls to +11.01% on the longer BTC sample.
- BTC Breakout is also positive across the reported BTC windows (+26.51% four-year default; +21.91% longer sample), but drops to +2.38% under stress costs and its DD reaches 14.42%.
- ETH EMA is positive (+24.00% default; +15.88% higher costs), but needs independent regime and concentration analysis before promotion.
- TrendBreakout is negative on ETH in both tested cost settings; the BTC edge does not generalise automatically.
- EMA is negative on BTC in all shown BTC scenarios; Bollinger is negative in every scenario. Neither is a promotion candidate in the current form.
- Several OOS breakers trip at the configured 15% threshold; a reported DD slightly above 15% can occur because the breaching closed trade is retained. The breaker is not a hard loss cap.
- Results are based on a single third-party candle archive, exclude funding and do not model historical spread/depth or actual fills. These are research leads, not evidence for live deployment.

The exact TraderXO scanner EMA 12/25 combination is included in the predeclared EMA parameter grid, but this family-level aggregate does not isolate its individual contribution. It must be evaluated on fixed, predeclared folds before drawing a conclusion.

### Next research priorities

1. Isolate fixed EMA 12/25 against the EMA family and a simple baseline without selecting parameters on the evaluation folds.
2. Run trade concentration, per-window return distribution, confidence intervals/bootstrap and regime-sliced analysis for BTC TrendBreakout, BTC Breakout and ETH EMA.
3. Validate third-party funding Parquet files and historical OI archives, or arrange a permitted EEA-region collector. Never label price-only results as funding-adjusted.
4. Add explicit gap-through-stop and cost stress reporting to the research summary.
5. Keep all candidates in research until forward/shadow tests and execution-quality measurements are available.


## Data provenance correction and research hold — 1 Dec 2026

**Important: the walk-forward figures in the preceding section are provisional and must not be treated as verified strategy performance.**

The run log showed that BTCUSDT 4h (14,646 candles, latest 2026-11-30 04:00 UTC) and ETHUSDT 4h (12,518 candles, latest 2026-11-30 04:00 UTC) were downloaded by GitHub Actions from the third-party Hugging Face dataset `rogerdehe/klines-bybit`. They were not fetched directly from Bybit in that run. The data were structurally checked and fresh at run time, but their third-party provenance means exchange accuracy/completeness has not been independently established.

The Bybit funding and open-interest download returned HTTP 403 from the GitHub-hosted runner. Therefore those walk-forward figures were **price-only**: no funding cashflows were included in the general strategy runs and no OI-based strategy data were available. They were not silently using old funding/OI files; the derivative download failed and derivative-specific steps were skipped. Consequently, the earlier return and drawdown figures are not valid as a final assessment of a perpetual-futures strategy.

The workflow has now been changed to fail closed for research: GitHub Actions no longer downloads candle, funding, or OI data from either Bybit or third-party archives. Research is skipped until all six externally supplied files exist in `market-data/`:
- `BTCUSDT_240.csv`, `ETHUSDT_240.csv`
- `BTCUSDT_funding.csv`, `ETHUSDT_funding.csv`
- `BTCUSDT_oi4h.csv`, `ETHUSDT_oi4h.csv`

The workflow reports row counts, first/last timestamps, coverage and freshness, validates the series schema, and requires funding/OI history before running derivative-aware walk-forward tests. No results should be promoted until the actual supplied files have been inspected and validated. The previous figures are retained only as historical exploratory output and are explicitly superseded by this hold.
