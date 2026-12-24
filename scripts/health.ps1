# NEETIITPro: is it running and ready? Optional environment: dev, staging or production. Exit code 0 only when ready.
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") status @args
exit $LASTEXITCODE
