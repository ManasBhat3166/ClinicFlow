# Only creates a brand-new deployment database. Never modifies clinic_db.
[CmdletBinding()]
param(
    [ValidateSet('demo','clinic')][string]$Mode,
    [ValidatePattern('^[A-Za-z0-9_]{1,63}$')][string]$AdminUser='postgres'
)
$ErrorActionPreference='Stop'
if (-not $Mode) {
    $Mode=Read-Host 'Type demo for synthetic records, or clinic for empty setup'
    if ($Mode -notin @('demo','clinic')) { throw 'Choose demo or clinic.' }
}
$Mode=$Mode.ToLowerInvariant()
$java=(Get-Command java -ErrorAction Stop).Source
$psql=(Get-Command psql -ErrorAction Stop).Source
$createdb=(Get-Command createdb -ErrorAction Stop).Source
$jar=Join-Path $PSScriptRoot 'app.jar'
$databaseDir=Join-Path $PSScriptRoot 'database'
$files=@('base_schema.sql','004_prescriptions.sql','005_appointments.sql','006_billing.sql','007_account_sessions.sql')
if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Run this from a generated release folder.' }
foreach ($file in $files) {
    if (-not (Test-Path -LiteralPath (Join-Path $databaseDir $file) -PathType Leaf)) { throw "Missing schema file: $file" }
}
$tag=(Get-Date -Format 'yyyyMMdd_HHmmss')+'_'+[Guid]::NewGuid().ToString('N').Substring(0,8)
$database="mediqueue_${Mode}_$tag"
$appRole="${database}_app"
Write-Host "New database: $database"
Write-Host "New restricted PostgreSQL role: $appRole"
Write-Host 'PostgreSQL data storage is controlled by the local server. No database dump is written to C:.'
if ($Mode -eq 'demo') { Write-Host 'Only synthetic demo records will be created. Do not use for real patient data.' }
else { Write-Host 'Empty clinic with one owner; no synthetic data. This is not production certification.' }
if ((Read-Host 'Type INITIALIZE to create this new database') -cne 'INITIALIZE') { Write-Host 'Cancelled.';return }
$old=[Environment]::GetEnvironmentVariable('PGPASSWORD','Process')
$secret=Read-Host "PostgreSQL administrator password for $AdminUser" -AsSecureString
try {
    $env:PGPASSWORD=[System.Net.NetworkCredential]::new('',$secret).Password
    function Run-Psql([string]$db,[string[]]$arguments) {
        & $psql -X -h localhost -p 5432 -U $AdminUser -w -d $db -v ON_ERROR_STOP=1 @arguments
        if ($LASTEXITCODE -ne 0) { throw "psql failed. Inspect the new database $database; no cleanup or overwrite was attempted." }
    }
    $version=& $psql -X -h localhost -p 5432 -U $AdminUser -w -d postgres -tA -v ON_ERROR_STOP=1 -c 'SHOW server_version_num;'
    if ($LASTEXITCODE -ne 0 -or "$version" -notmatch '^\d+$' -or [int]$version -lt 170000) { throw 'The base schema dump requires PostgreSQL 17 or newer.' }
    & $createdb -h localhost -p 5432 -U $AdminUser -w --template=template0 $database
    if ($LASTEXITCODE -ne 0) { throw 'Could not create a new database; no schema changes applied.' }
    foreach ($file in $files) { Run-Psql $database @('-f',(Join-Path $databaseDir $file)) }
    Run-Psql $database @('-c',"ALTER DATABASE $database SET timezone TO 'Asia/Kolkata'; REVOKE CONNECT ON DATABASE $database FROM PUBLIC; REVOKE CREATE ON SCHEMA public FROM PUBLIC;")
    # No application password or owner password on the CLI. Java prompts interactively.
    & $java -Xms32m -Xmx256m '-Duser.timezone=Asia/Kolkata' -jar $jar --initialize-clinic $database $AdminUser
    if ($LASTEXITCODE -ne 0) { throw "Clinic initialization failed. Review $database separately; no original database changed." }
    # \\password prompts securely and does not include cleartext password in SQL.
    Run-Psql $database @('-c',"CREATE ROLE $appRole NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT;")
    Write-Host "Set a strong database password for $appRole (different from the clinic owner password)."
    Run-Psql $database @('-c',"\password $appRole")
    $grants=@"
GRANT CONNECT ON DATABASE $database TO $appRole;
GRANT USAGE ON SCHEMA public TO $appRole;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO $appRole;
GRANT INSERT, UPDATE ON public.users, public.doctors, public.patients, public.tokens, public.visits, public.visit_notes, public.clinic_settings, public.prescriptions, public.prescription_items, public.appointments, public.bills, public.bill_items TO $appRole;
GRANT UPDATE ON public.clinics TO $appRole;
GRANT INSERT ON public.staff_account_events TO $appRole;
GRANT DELETE ON public.prescriptions, public.prescription_items TO $appRole;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO $appRole;
ALTER ROLE $appRole LOGIN;
"@
    Run-Psql $database @('-c',$grants)
    Write-Host "Setup complete. Database: $database"
    Write-Host "Application DB username: $appRole"
    Write-Host 'Use Start-MediQueue.cmd and enter the above database/username and the application DB password. Never share owner or DB passwords.'
} finally {
    [Environment]::SetEnvironmentVariable('PGPASSWORD',$old,'Process')
    $secret.Dispose()
}
