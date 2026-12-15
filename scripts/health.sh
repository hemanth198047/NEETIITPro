#!/usr/bin/env bash
# Prints liveness and readiness. Exit code 0 only when ready.
source "$(dirname "$0")/_env.sh"
echo "health: $(curl -s "http://localhost:$PORT/api/v1/health" || echo unreachable)"
echo "ready:  $(curl -s "http://localhost:$PORT/api/v1/ready" || echo unreachable)"
curl -fs "http://localhost:$PORT/api/v1/ready" >/dev/null
