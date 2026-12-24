# NEETIITPro: DESTRUCTIVE: empty the dev database (asks you to type its name). Also: reset-dev-db.ps1 staging.
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") reset-db @args
exit $LASTEXITCODE
