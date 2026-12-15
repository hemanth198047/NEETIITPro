param([Parameter(Mandatory)][string]$File, [string]$Target = "neetiitpro_restore_check")
. "$PSScriptRoot\_env.ps1"; if ($Target -eq "neetiitpro") { Write-Host "Refusing to restore over the live 'neetiitpro' database."; exit 1 }
$env:PGPASSWORD = $env:DB_PASSWORD
psql -h localhost -U $env:DB_USER -d postgres -v ON_ERROR_STOP=1 -c "DROP DATABASE IF EXISTS `"$Target`"" -c "CREATE DATABASE `"$Target`""
pg_restore -h localhost -U $env:DB_USER -d $Target --no-owner $File; Write-Host "Restored into '$Target'."
