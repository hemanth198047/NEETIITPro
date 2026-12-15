# NEETIITPro: start. Thin wrapper around scripts/run.mjs (the same launcher runs on Windows, macOS and Linux).
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") start @args
exit $LASTEXITCODE
