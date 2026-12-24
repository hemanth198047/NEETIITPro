#!/usr/bin/env bash
# NEETIITPro: start the app (if needed), install the mobile app and start Expo for a phone.
command -v node >/dev/null 2>&1 || { echo "Node.js 20 or newer is required: https://nodejs.org"; exit 1; }
exec node "$(cd "$(dirname "$0")" && pwd)/run.mjs" mobile "$@"
