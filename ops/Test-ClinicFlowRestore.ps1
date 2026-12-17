# Restores only into a newly created disposable database. Never replaces an existing DB.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$BackupFile,
    [string]$DbUser = 'postgres',
    [string]$DbHost = 'localhost',
    [int]$DbPort = 5432
)
$ErrorActionPreference = 'Stop'
foreach ($tool in @('createdb','pg_restore','psql')) { Get-Command $tool -ErrorAction Stop | Out-Null }
$archive = (Get-Item -LiteralPath $BackupFile -ErrorAction Stop).FullName
if (-not $archive.StartsWith('D:\ClinicFlow-Backups\',[StringComparison]::OrdinalIgnoreCase) -or
    [IO.Path]::GetExtension($archive) -ne '.backup') {
    throw 'Choose a completed .backup file inside D:\ClinicFlow-Backups.'
}
if (-not (Test-Path -LiteralPath "$archive.sha256" -PathType Leaf)) { throw 'Missing SHA256 sidecar. Use a complete backup from Backup-ClinicFlow.ps1.' }
$expected = (Get-Content -LiteralPath "$archive.sha256" -Raw).Trim()
$actual = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash
if ($expected -notmatch '^[0-9a-fA-F]{64}$' -or $expected -ne $actual) { throw 'Backup checksum mismatch. Nothing restored.' }
& pg_restore --list $archive | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Backup archive cannot be read.' }
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$unique = [Guid]::NewGuid().ToString('N').Substring(0,8)
$testDatabase = "clinicflow_restore_${stamp}_$unique"
Write-Host "Creating NEW disposable database: $testDatabase"
Write-Host 'The restore database uses PostgreSQL server storage, which may be on C:. Check free space before continuing.'
if ((Read-Host 'Type RESTORE to create the separate test database') -cne 'RESTORE') { Write-Host 'Cancelled. No database created.'; return }
& createdb -h $DbHost -p $DbPort -U $DbUser -W $testDatabase
if ($LASTEXITCODE -ne 0) { throw 'Could not create a brand-new test database. Nothing restored.' }
Write-Host "Restoring into $testDatabase; your original database is not modified."
& pg_restore -h $DbHost -p $DbPort -U $DbUser -W --exit-on-error --single-transaction --no-owner --no-privileges -d $testDatabase $archive
if ($LASTEXITCODE -ne 0) { throw "Restore failed. Inspect the separate database $testDatabase; it was not deleted automatically." }
$sql = "SELECT 'clinics' AS table_name,count(*) AS row_count FROM public.clinics UNION ALL SELECT 'users',count(*) FROM public.users UNION ALL SELECT 'patients',count(*) FROM public.patients UNION ALL SELECT 'tokens',count(*) FROM public.tokens UNION ALL SELECT 'visits',count(*) FROM public.visits UNION ALL SELECT 'prescriptions',count(*) FROM public.prescriptions UNION ALL SELECT 'appointments',count(*) FROM public.appointments UNION ALL SELECT 'bills',count(*) FROM public.bills;"
& psql -h $DbHost -p $DbPort -U $DbUser -W -d $testDatabase -v ON_ERROR_STOP=1 -c $sql
if ($LASTEXITCODE -ne 0) { throw "Restore completed but core-table verification failed in $testDatabase." }
Write-Host "Restore rehearsal completed: $testDatabase"
Write-Host 'Review counts and test the restored app locally. This database contains a copy of private data. Clean it up explicitly when finished.'
