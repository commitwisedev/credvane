#!/usr/bin/env bash
# Puts Credvane back to an empty state: its database schema, its OpenBao, and the WireMock stand-in service.
# Keycloak (users, realm) is left alone. Stop Credvane first.
set -euo pipefail
cd "$(dirname "$0")/../../.."
MISE="$(command -v mise || echo "$HOME/.local/bin/mise")"

read -r -p "Delete Credvane's data, its OpenBao volume and the WireMock stubs? [y/N] " answer
[ "$answer" = "y" ] || { echo "nothing changed"; exit 0; }

"$MISE" --yes run db-reset
docker compose -f docs/dev/docker-compose.deps.yaml down openbao
docker volume rm credvane_openbao-data >/dev/null 2>&1 || true
docker compose -f docs/dev/docker-compose.deps.yaml up -d openbao
curl -fsS -X POST http://localhost:8089/__admin/reset >/dev/null && echo "WireMock reset"
echo "Start Credvane again; it recreates its schema and the default organization."
