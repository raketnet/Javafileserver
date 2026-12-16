#!/usr/bin/env bash
set -euo pipefail
tmp=$(mktemp -d)
pid=""
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  rm -rf "$tmp"
}
trap cleanup EXIT
jar=riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar
unzip -p "$jar" META-INF/services/dk.dc.riddler.spi.StorageProvider > "$tmp/providers"
grep -Fx 'dk.dc.riddler.filesystem.FilesystemStorageProvider' "$tmp/providers"
grep -Fx 'dk.dc.riddler.postgres.PostgresStorageProvider' "$tmp/providers"
grep -Fx 'dk.dc.riddler.composed.ComposedStorageProvider' "$tmp/providers"
grep -Fx 'dk.dc.riddler.composed.CasStorageProvider' "$tmp/providers"
grep -Fx 'dk.dc.riddler.composed.CasS3StorageProvider' "$tmp/providers"
SECURITY_MODE=development PORT=17070 STORAGE_TYPE=filesystem STORAGE_PATH="$tmp/data" java -jar "$jar" > "$tmp/server.log" 2>&1 &
pid=$!
for i in {1..30}; do
  if curl -fsS http://localhost:17070/health/ready >/dev/null 2>&1; then break; fi
  if ! kill -0 "$pid" 2>/dev/null; then cat "$tmp/server.log"; exit 1; fi
  sleep 1
done
curl -fsS http://localhost:17070/health/ready
printf 'riddler-smoke' > "$tmp/input"
curl -fsS -D "$tmp/headers" -o "$tmp/response" -F "file=@$tmp/input" http://localhost:17070/api/v1/files
location=$(awk 'tolower($1)=="location:" {gsub(/\r/,"",$2); print $2}' "$tmp/headers")
[[ "$location" == /api/v1/files/* ]]
curl -fsS "http://localhost:17070$location" > "$tmp/output"
cmp "$tmp/input" "$tmp/output"
curl -fsS -X DELETE "http://localhost:17070$location"
