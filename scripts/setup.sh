#!/usr/bin/env bash
# Compiles the backend and builds the web app without starting anything.
exec node "$(cd "$(dirname "$0")" && pwd)/run.mjs" build "$@"
