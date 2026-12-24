#!/usr/bin/env bash
# NEETIITPro: build and start. Optional environment: dev (default), staging or production.
command -v node >/dev/null 2>&1 || { echo "Node.js 20 or newer is required: https://nodejs.org"; exit 1; }
exec node "$(cd "$(dirname "$0")" && pwd)/run.mjs" start "$@"
