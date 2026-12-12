#!/usr/bin/env bash
# Benchmark pentru /api/app pe o baza PostgreSQL noua, identic inainte si dupa o schimbare.
# Folosire (din radacina repo-ului): bash docs/benchmark/bench.sh <eticheta>
# Iesire: docs/benchmark/<eticheta>.csv
#
# Baza de dev nu se atinge: containerul notificari-bench (port 5499) e temporar
# si dispare la final. Toate canalele sunt fortate pe mock si dispecerul nu
# ruleaza, deci nu pleaca niciun mesaj real si nu exista SQL in fundal.
set -euo pipefail

LABEL=${1:?eticheta lipseste}
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LOG="$ROOT/docs/benchmark/.app-$LABEL.log"
cd "$ROOT/backend"

# modernizer e sarit: pe 92b9c8a pica deja (DeliveryExecutor.java:86), iar aici conteaza doar jar-ul.
./mvnw -q -DskipTests -Dmodernizer.skip=true package
JAR=$(ls target/notificari-mud-*.jar | grep -v plain | head -1)

docker rm -f notificari-bench >/dev/null 2>&1 || true
docker run --rm -d --name notificari-bench -p 127.0.0.1:5499:5432 \
  -e POSTGRES_USER=notificariMud -e POSTGRES_DB=bench -e POSTGRES_HOST_AUTH_METHOD=trust \
  postgres:18 -c shared_preload_libraries=pg_stat_statements -c pg_stat_statements.track_utility=off >/dev/null
APP_PID=
cleanup() {
  [ -n "$APP_PID" ] && kill "$APP_PID" 2>/dev/null || true
  docker rm -f notificari-bench >/dev/null 2>&1 || true
}
trap cleanup EXIT

# Serverul temporar din initdb asculta doar pe socket; cel final asculta si pe TCP.
for _ in $(seq 60); do
  docker exec notificari-bench pg_isready -q -h 127.0.0.1 -U notificariMud -d bench && break
  sleep 1
done
docker exec notificari-bench psql -q -U notificariMud -d bench -c "create extension pg_stat_statements"

java -jar "$JAR" \
  --spring.datasource.url=jdbc:postgresql://localhost:5499/bench \
  --application.messaging.dispatcher.poll-interval=1h \
  --application.messaging.channels.email.provider=mock \
  --application.messaging.channels.telegram.provider=mock \
  --application.messaging.channels.discord.provider=mock \
  --logging.level.ROOT=WARN --logging.level.md.mud.notificari=WARN --logging.level.tech.jhipster=WARN \
  >"$LOG" 2>&1 &
APP_PID=$!

for _ in $(seq 180); do
  curl -fs localhost:8080/management/health >/dev/null 2>&1 && break
  kill -0 "$APP_PID" 2>/dev/null || { echo "aplicatia s-a oprit, vezi $LOG"; exit 1; }
  sleep 1
done

python "$ROOT/docs/benchmark/bench.py" "$ROOT/docs/benchmark/$LABEL.csv"
