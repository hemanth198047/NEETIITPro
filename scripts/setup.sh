#!/usr/bin/env bash
# NEETIITPro: compile the backend and build the web app without starting anything.
command -v node >/dev/null 2>&1 || { echo "Node.js 20 or newer is required: https://nodejs.org"; exit 1; }
exec node "$(cd "$(dirname "$0")" && pwd)/run.mjs" build "$@"
