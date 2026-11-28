#!/usr/bin/env bash
# Rebuilds the offline defense bundle from the three sibling repositories.
#
# Usage (from any directory, Git Bash on Windows or bash on Linux):
#   docker/bundle/build-bundle.sh <bundle-dir>
#
# It builds the four images, pulls the pinned Mailpit, saves all five as tar files,
# copies compose.bundle.yaml (as compose.yaml) and the tfdf_riesgo model, and creates
# FRESH local-only secrets when the bundle has none. It never copies production secrets
# and never writes the seed dump: that step is manual, see docs/local-bundle.md.
set -euo pipefail

TAG=defense-2026-11
MAILPIT=axllent/mailpit:v1.27.10
API_DIR=$(cd "$(dirname "$0")/../.." && pwd)
ROOT=$(cd "$API_DIR/.." && pwd)
OUT=${1:?Pass the bundle directory, for example ../ue6-bundle-defensa}
mkdir -p "$OUT"/{images,secrets,models,seed}
OUT=$(cd "$OUT" && pwd)

# Build contexts are committed HEAD exported with LF endings, never the working tree: a
# Windows checkout with core.autocrlf=true writes CRLF shell scripts, and `#!/bin/sh\r`
# makes restore.sh, init.sh and the API healthcheck fail with "no such file or directory".
# Uncommitted changes are therefore NOT in the images.
context() { git -C "$1" -c core.autocrlf=false archive --format=tar HEAD; }
context "$API_DIR" | docker build -t "ue6/db:$TAG" -f docker/postgres/Dockerfile -
context "$API_DIR" | docker build -t "ue6/api:$TAG" -
context "$ROOT/ue6dejunio-ia" | docker build --platform linux/amd64 -t "ue6/ia:$TAG" -
# The browser origin is baked in at build time; it must match CORS_ORIGINS in the compose file.
context "$ROOT/ue6dejunio-web" \
  | docker build --build-arg VITE_API_URL=http://localhost:8080/api -t "ue6/web:$TAG" -
docker pull --platform linux/amd64 "$MAILPIT"

# One platform per tar: with the containerd image store a multi-platform index would
# otherwise reference layers that were never pulled, and the target is always amd64.
for svc in db api ia web; do
  docker save --platform linux/amd64 -o "$OUT/images/ue6-$svc.tar" "ue6/$svc:$TAG"
done
docker save --platform linux/amd64 -o "$OUT/images/mailpit.tar" "$MAILPIT"

cp "$API_DIR/compose.bundle.yaml" "$OUT/compose.yaml"
printf 'COMPOSE_PROJECT_NAME=ue6demo\nUE6_DATABASE_MODE=restore\n' > "$OUT/.env"
rm -rf "$OUT/models/tfdf_riesgo"
cp -r "$ROOT/ue6dejunio-ia/models/tfdf_riesgo" "$OUT/models/"

# Secrets: generated once, kept on later rebuilds so an existing volume keeps working.
# Values never reach stdout. `tr -d '\r\n'` strips the CRLF that openssl prints on Windows.
secret() { test -s "$OUT/secrets/$1" || openssl rand -hex "$2" | tr -d '\r\n' > "$OUT/secrets/$1"; }
secret db_admin_password.txt 24
secret db_password.txt 24
secret prediction_token.txt 32
if ! test -s "$OUT/secrets/jwt_private.pem"; then
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 2>/dev/null \
    | tr -d '\r' > "$OUT/secrets/jwt_private.pem"
  openssl pkey -in "$OUT/secrets/jwt_private.pem" -pubout | tr -d '\r' > "$OUT/secrets/jwt_public.pem"
fi

test -s "$OUT/seed/ue6-demo.dump" || echo "WARNING: $OUT/seed/ue6-demo.dump is missing (manual step)." >&2
du -sh "$OUT"
