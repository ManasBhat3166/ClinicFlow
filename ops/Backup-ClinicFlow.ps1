# Windows PowerShell 5.1+, PostgreSQL client tools on PATH.
[CmdletBinding()]
param(
    [ValidatePattern('^[a-zA-Z0-9_]+$')][string]$Database = 'clinic_db',
    [string]$DbUser = 'postgres',
    [string]$DbHost = 'localhost',
    [int]$DbPort = 5432
)
$ErrorActionPreference = 'Stop'
$backupDirectory = 'D:\ClinicFlow-Backups'
foreach ($tool in @('pg_dump','pg_restore')) { Get-Command $tool -ErrorAction Stop | Out-Null }
if (-not (Test-Path -LiteralPath 'D:\' -PathType Container)) { throw 'D: is unavailable. No backup was created.' }
New-Item -ItemType Directory -Path $backupDirectory -Force | Out-Null
if ((Get-Item -LiteralPath $backupDirectory).Attributes -band [IO.FileAttributes]::ReparsePoint) {
    throw 'The backup folder must be a real directory on D:, not a link.'
}
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$unique = [Guid]::NewGuid().ToString('N').Substring(0,8)
$final = Join-Path $backupDirectory "$Database-$stamp-$unique.backup"
$partial = "$final.partial"
$hashPartial = "$final.sha256.partial"
try {
    Write-Host "Backing up $Database to $backupDirectory. Enter the PostgreSQL password when requested."
    & pg_dump -h $DbHost -p $DbPort -U $DbUser -d $Database --format=custom -W -f $partial
    if ($LASTEXITCODE -ne 0) { throw "pg_dump failed (exit $LASTEXITCODE)." }
    & pg_restore --list $partial | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Archive list verification failed (exit $LASTEXITCODE)." }
    $checksum = (Get-FileHash -LiteralPath $partial -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -LiteralPath $hashPartial -Value $checksum -Encoding ASCII
    Move-Item -LiteralPath $partial -Destination $final
    Move-Item -LiteralPath $hashPartial -Destination "$final.sha256"
    Write-Host "Backup saved: $final"
    Write-Host "SHA256: $checksum"
    Write-Host 'Archive listing verified. A separate restore rehearsal is still required.'
} finally {
    # Remove only incomplete files created during this invocation.
    foreach ($file in @($partial,$hashPartial)) {
        if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file -Force }
    }
}
