#!/usr/bin/env bash
# Создаёт публичный репозиторий GitHub и загружает проект. Запускать из папки bybit-bot.
# Нужен токен GitHub (classic) с правами repo и workflow: GITHUB_TOKEN=... bash publish.sh [имя-репозитория]
set -e
: "${GITHUB_TOKEN:?Задайте переменную GITHUB_TOKEN}"
REPO="${1:-bybit-bot}"
AUTH="Authorization: Bearer $GITHUB_TOKEN"

LOGIN=$(curl -s -H "$AUTH" https://api.github.com/user | grep -m1 '"login"' | cut -d'"' -f4)
[ -n "$LOGIN" ] || { echo "Токен не принят GitHub"; exit 1; }

CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H "$AUTH" https://api.github.com/user/repos \
  -d "{\"name\":\"$REPO\",\"private\":false}")
echo "Создание репозитория: HTTP $CODE (201 создан, 422 уже существует)"

[ -d .git ] || git init -q -b main
git add -A
git -c user.name=bybit-bot -c user.email=bot@users.noreply.github.com commit -q -m "Этап 1: загрузка рыночных данных" || true
git remote remove origin 2>/dev/null || true
git remote add origin "https://github.com/$LOGIN/$REPO.git"
BASIC=$(printf 'x-access-token:%s' "$GITHUB_TOKEN" | base64 -w0)
git -c http.extraheader="Authorization: Basic $BASIC" push -u origin main

echo "Готово: https://github.com/$LOGIN/$REPO/actions"
