#!/usr/bin/env bash
# One command: checks tools, prepares the database, compiles the backend, installs and builds the web app, starts everything, opens the browser.
exec node "$(cd "$(dirname "$0")" && pwd)/run.mjs" start "$@"
