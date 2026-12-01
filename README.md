# bybit-bot — этап 1: загрузка и проверка рыночных данных

Без API-ключей, только публичные данные Bybit (USDT Perpetual).

## Автоматика (GitHub Actions)
При каждом push, вручную и ежедневно workflow: собирает bot-cli.jar, докачивает свечи (BTCUSDT, ETHUSDT; 1m, 3m, 5m, 15m, 1h, 4h),
повторно запускает загрузку (проверка докачки), запускает check и публикует всё в Releases (тег data-latest):
bot-cli.jar, data.zip, download.txt, incremental.txt, check.txt.

## Публикация проекта
    GITHUB_TOKEN=<токен classic с правами repo и workflow> bash publish.sh bybit-bot

## Ручной запуск (Termux)
    pkg install openjdk-17
    java -jar bot-cli.jar download --symbols BTCUSDT,ETHUSDT --intervals 1,3,5,15,60,240 --days 365
    java -jar bot-cli.jar check

## Funding и open interest (4h)
    java -jar bot-cli.jar download-deriv --symbols BTCUSDT,ETHUSDT --days 1460
    java -jar bot-cli.jar walkforward --strategy funding --interval 240 --train-days 120 --test-days 60
    java -jar bot-cli.jar walkforward --strategy oi --interval 240 --train-days 120 --test-days 60
Стратегии funding и oi считаются только на 4h. Сетки параметров зафиксированы в Grids.kt, подгонять их после просмотра результатов нельзя.

## Funding в P&L

По умолчанию funding в сделках не учитывается (`--funding off`). Флаг `--funding on` вычитает funding за время удержания (нужны данные после `download-deriv`):

    java -jar bot-cli.jar walkforward --strategy breakout --symbol BTCUSDT --interval 240 --funding on --out long

Положительная ставка: лонги платят, шорты получают. Размер позиции для funding равен размеру входа.
