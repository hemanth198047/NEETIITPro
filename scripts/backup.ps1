. "$PSScriptRoot\_env.ps1"; $db = ($env:DB_URL -split '/')[-1]; New-Item -ItemType Directory -Force "$Root\backups" | Out-Null
$out = "$Root\backups\neetiitpro-$((Get-Date).ToUniversalTime().ToString('yyyyMMddTHHmmssZ')).dump"
$env:PGPASSWORD = $env:DB_PASSWORD; pg_dump -h localhost -U $env:DB_USER -Fc -f $out $db; Write-Host "Backup written: $out"
