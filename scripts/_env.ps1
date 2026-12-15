# Shared environment loader for Windows PowerShell scripts. Reads ..\.env if present.
$Root = Split-Path -Parent $PSScriptRoot
$RunDir = Join-Path $Root ".run"; New-Item -ItemType Directory -Force -Path $RunDir | Out-Null
$envFile = Join-Path $Root ".env"
if (Test-Path $envFile) { Get-Content $envFile | ForEach-Object { if ($_ -match '^\s*([A-Z_]+)\s*=\s*([^#]*?)\s*(#.*)?$') { Set-Item -Path "Env:$($Matches[1])" -Value $Matches[2] } } }
function Set-Default($n, $v) { if (-not (Test-Path "Env:$n")) { Set-Item -Path "Env:$n" -Value $v } }
Set-Default APP_ENV "dev"; Set-Default PORT "8080"; Set-Default DB_URL "jdbc:postgresql://localhost:5432/neetiitpro"
Set-Default DB_USER "neetiitpro"; Set-Default DB_PASSWORD "neetiitpro_dev_only"
Set-Default SEED_DIR (Join-Path $Root "content\seed"); Set-Default WEB_DIST (Join-Path $Root "frontend\web\dist")
function Get-BackendClasspath {
  $m = Join-Path $Root "backend\target"; $o = Join-Path $Root "backend\build"
  if ((Test-Path "$m\classes\db\migration\index.txt") -and (Test-Path "$m\lib")) { return "$m\classes;$m\lib\*" } else { return "$o\classes;$o\lib\*" }
}
