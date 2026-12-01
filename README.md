# bybit-bot — этап 1: загрузка и проверка рыночных данных

Без API-ключей, только публичные данные Bybit (USDT Perpetual). Проект содержит сборщик данных, CLI и исследовательский бэктестер; исполнения реальных ордеров в проекте нет.

## Автоматика (GitHub Actions)

При push и pull request запускаются Gradle tests. Публикация `bot-cli.jar` в Release `data-latest` выполняется только после успешных тестов при push в `main`. Ручной запуск доступен через Actions. Ежедневного расписания сейчас нет.

## Ручной запуск (Termux)

    pkg install openjdk-17
    java -jar bot-cli.jar download --symbols BTCUSDT,ETHUSDT --intervals 1,3,5,15,60,240 --days 365
    java -jar bot-cli.jar check

## Funding и open interest (4h)

    java -jar bot-cli.jar download-deriv --symbols BTCUSDT,ETHUSDT --days 1460
    java -jar bot-cli.jar walkforward --strategy funding --interval 240 --train-days 120 --test-days 60
    java -jar bot-cli.jar walkforward --strategy oi --interval 240 --train-days 120 --test-days 60

Стратегии funding и oi считаются только на 4h. Сетки параметров фиксированы заранее; подгонять их после просмотра результатов нельзя.

Перед backtest и walk-forward CLI автоматически проверяет выбранный набор свечей. Если обнаружены пропуски, дубликаты, неверные OHLCV, несортированные/неверно выровненные временные метки или незакрытые свечи, расчёт останавливается — сначала исправьте данные и повторите `check` / `download --refresh-days N`.

## Funding в P&L

По умолчанию funding в сделках не учитывается (`--funding off`). Флаг `--funding on` вычитает funding за время удержания (нужны данные после `download-deriv`):

    java -jar bot-cli.jar walkforward --strategy breakout --symbol BTCUSDT --interval 240 --funding on --out long

Положительная ставка: лонги платят, шорты получают. Размер позиции для funding равен размеру входа.

## Ограничения интерпретации

Основные суммы сделок и аддитивная просадка выражены относительно условного размера позиции. Дополнительно CLI показывает модельный результат при реинвестировании 100% капитала после каждой закрытой сделки и реализованную просадку капитала на точках закрытия сделок. Эта упрощённая модель предполагает одну позицию за раз и не учитывает внутрисделочную переоценку, плечо, маржу, ликвидации и ограничения размера позиции. Buy-and-hold сравнение не включает торговые издержки и funding. Бэктест не доказывает наличие будущего преимущества стратегии и не является основанием для торговли реальными средствами.
