# NEETIITPro: start the app (if needed), install the mobile app and start Expo for a phone.
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") mobile @args
exit $LASTEXITCODE
