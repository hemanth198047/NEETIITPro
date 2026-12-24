# NEETIITPro: stop. Optional environment: dev (default), staging or production; dev --all also stops the dev database.
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") stop @args
exit $LASTEXITCODE
