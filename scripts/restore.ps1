# NEETIITPro: restore a backup into a scratch database: restore <file.dump> [dev|staging|production] [--target=name].
$ErrorActionPreference = "Stop"
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Host "Node.js 20 or newer is required: https://nodejs.org"; exit 1 }
& node (Join-Path $PSScriptRoot "run.mjs") restore @args
exit $LASTEXITCODE
