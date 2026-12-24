#!/usr/bin/env bash
# NEETIITPro: restore a backup into a scratch database: restore <file.dump> [dev|staging|production] [--target=name].
command -v node >/dev/null 2>&1 || { echo "Node.js 20 or newer is required: https://nodejs.org"; exit 1; }
exec node "$(cd "$(dirname "$0")" && pwd)/run.mjs" restore "$@"
