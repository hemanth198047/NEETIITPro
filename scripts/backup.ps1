# NEETIITPro: database backup into backups/. Optional environment: dev, staging or production.
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") backup @args
exit $LASTEXITCODE
