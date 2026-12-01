# Binance USD-M historical data source audit

Status: source/schema review only. No Binance archive has yet been downloaded into this repository, checksum-verified, or used in a backtest.

## Scope

This is a separate research dataset for BTCUSDT and ETHUSDT USD-M perpetual futures. It must never be labelled as Bybit data or merged into the Bybit dataset. The existing Bybit downloader and API defaults remain unchanged.

Official archive root: https://data.binance.vision/

Official publisher documentation: https://github.com/binance/binance-public-data

## Candidate archive layout

- USD-M futures 4h candles (monthly):
  `data/futures/um/monthly/klines/{SYMBOL}/4h/{SYMBOL}-4h-YYYY-MM.zip`
- USD-M funding rate (monthly):
  `data/futures/um/monthly/fundingRate/{SYMBOL}/{SYMBOL}-fundingRate-YYYY-MM.zip`
- USD-M metrics (daily):
  `data/futures/um/daily/metrics/{SYMBOL}/{SYMBOL}-metrics-YYYY-MM-DD.zip`

Each archive is expected to have a sibling `.zip.CHECKSUM`; verify SHA-256 before parsing. The official Binance public-data README confirms the archive service, USD-M futures klines source, daily/monthly publication model, and checksum convention.

## Required normalization

Existing CLI CSV schemas are:
- candles: `openTime,open,high,low,close,volume,turnover`
- derivative series: `time,value`

For Binance USD-M klines, map columns 0..5 and quote-asset volume (column 7) to the candle schema. Timestamps are milliseconds. Keep only fully closed 4h candles; validate alignment, monotonicity, uniqueness, OHLC consistency, and gaps.

For funding, map the archive's funding timestamp and funding-rate value into `time,value`. Preserve the original funding event timestamps; do not aggregate rates into 4h candles.

For metrics/OI, do not assume the CSV schema without inspecting a real downloaded archive. The likely metric is `sumOpenInterest`, but the exact column names, timestamp convention, cadence, and availability must be confirmed from sample files. If normalizing to 4h, choose the last valid observation at or before each 4h candle close and record the sampling rule. Never forward-fill across long gaps or imply that the sampled series is native 4h OI.

## Validation gates before any backtest

1. Download one sample archive for each series and symbol.
2. Verify each archive against Binance's published SHA-256.
3. Inspect headers and first/last rows; record source URL, archive date, checksum, row count, first/last timestamp.
4. Confirm coverage and expected cadence for every month/day. Missing files or rows must be reported, not silently skipped.
5. Check funding timestamps and rate units; confirm funding cash-flow sign convention against the backtest implementation.
6. Check OI units and whether the metric is contract quantity or notional value; do not mix the two.
7. Generate the six normalized files for BTC/ETH only after the above checks pass.
8. Keep Binance and Bybit backtests separate, label venue on every report, and compare only as an independent robustness check.

## Known limitation

Binance's public USD-M open-interest-history REST endpoint documents availability of only the latest month. Long-history OI must therefore come from archived metrics files or another explicitly identified source; it cannot be claimed to be complete based on the REST endpoint. The metrics archive itself still needs sample-level verification before use.

## Current decision

No strategy conclusions are authorized from this source yet. Do not change the Bybit API base URL, do not substitute spot data, and do not run the existing six-file research workflow with mixed-venue files.
