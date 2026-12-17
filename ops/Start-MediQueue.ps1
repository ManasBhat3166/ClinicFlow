# Delivered application: one local service, one browser address.
[CmdletBinding()]
param(
    [string]$Database,
    [string]$DbUser,
    [ValidateRange(1024,65535)][int]$Port = 8080,
    [ValidatePattern('^[A-Za-z0-9_+/-]{1,64}$')][string]$TimeZone = 'Asia/Kolkata',
    [switch]$NoBrowser
)
$ErrorActionPreference = 'Stop'
$java = (Get-Command java -ErrorAction Stop).Source
if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'app.jar') -PathType Leaf) -or
    -not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'web/index.html') -PathType Leaf)) {
    throw 'Use the generated MediQueue release folder (Build-MediQueueRelease.ps1), not the source folder.'
}
if (-not $Database) { $Database = Read-Host 'Database name (exact initialized local database name)' }
if (-not $DbUser) { $DbUser = Read-Host 'PostgreSQL application username' }
if ($Database -notmatch '^[A-Za-z0-9_]{1,63}$' -or $DbUser -notmatch '^[A-Za-z0-9_]{1,63}$') { throw 'Invalid database or username.' }
if ($DbUser -eq 'postgres') { Write-Warning 'Use a restricted app role for new installations; postgres is for a local development/demo database only.' }
$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,$Port)
try { $listener.Start() } catch { throw "Local port $Port is in use. Stop the old server or choose a different -Port." }
finally { $listener.Stop() }
$keys = @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD','SPRING_DATASOURCE_HIKARI_CONNECTION_INIT_SQL','JWT_SECRET','APP_JWT_SECRET','APP_JWT_EXPIRATION','SPRING_JPA_HIBERNATE_DDL_AUTO','SPRING_JPA_SHOW_SQL','SPRING_SQL_INIT_MODE','SERVER_ADDRESS','SERVER_PORT','SERVER_SSL_ENABLED','SPRING_WEB_RESOURCES_STATIC_LOCATIONS','APP_CORS_ALLOWED_ORIGINS','SERVER_ERROR_INCLUDE_MESSAGE','SERVER_ERROR_INCLUDE_STACKTRACE')
$previous = @{}
foreach ($key in $keys) { $previous[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
$entered = Read-Host 'PostgreSQL application password' -AsSecureString
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 64
$process = $null
try {
    $rng.GetBytes($bytes)
    $env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/$Database"
    $env:SPRING_DATASOURCE_USERNAME = $DbUser
    $env:SPRING_DATASOURCE_PASSWORD = [System.Net.NetworkCredential]::new('', $entered).Password
    Remove-Item Env:SPRING_DATASOURCE_HIKARI_CONNECTION_INIT_SQL -ErrorAction SilentlyContinue
    $env:JWT_SECRET = [Convert]::ToBase64String($bytes)
    $env:APP_JWT_SECRET = $env:JWT_SECRET
    $env:APP_JWT_EXPIRATION = '28800000'
    $env:SPRING_JPA_HIBERNATE_DDL_AUTO = 'none'
    $env:SPRING_JPA_SHOW_SQL = 'false'
    $env:SPRING_SQL_INIT_MODE = 'never'
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:SERVER_PORT = "$Port"
    $env:SERVER_SSL_ENABLED = 'false'
    $env:SPRING_WEB_RESOURCES_STATIC_LOCATIONS = 'file:./web/'
    $env:APP_CORS_ALLOWED_ORIGINS = "http://127.0.0.1:$Port,http://localhost:$Port"
    $env:SERVER_ERROR_INCLUDE_MESSAGE = 'never'
    $env:SERVER_ERROR_INCLUDE_STACKTRACE = 'never'
    $url = "http://127.0.0.1:$Port"
    $process = Start-Process -FilePath $java -ArgumentList @('-Xms64m','-Xmx512m',"-Duser.timezone=$TimeZone",'-jar','app.jar') -WorkingDirectory $PSScriptRoot -NoNewWindow -PassThru
    # Clear the parent process environment immediately; child has its own copy.
    foreach ($key in $keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
    $ready = $false
    for ($i=0; $i -lt 90; $i++) {
        if ($process.HasExited) { throw "MediQueue stopped during startup (exit $($process.ExitCode))." }
        try {
            $health = Invoke-RestMethod -Uri "$url/api/health" -TimeoutSec 2
            if ($health.status -eq 'UP' -and $health.database -eq 'CONNECTED' -and $health.databaseName -eq $Database) {
                $shell = Invoke-WebRequest -Uri "$url/login" -UseBasicParsing -TimeoutSec 2
                if ($shell.StatusCode -eq 200 -and $shell.Content -match '<div id="root"') { $ready=$true; break }
            }
        } catch { }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw 'Readiness check failed. Confirm database, migration 007, Java and console output.' }
    Write-Host "MediQueue ready: $url"
    Write-Host 'Keep this terminal open. Press Ctrl+C to stop. All sessions require sign-in again after restart.'
    if (-not $NoBrowser) { Start-Process $url }
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw "MediQueue exited with code $($process.ExitCode)." }
} finally {
    foreach ($key in $keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
    if ($null -ne $process -and -not $process.HasExited) { Stop-Process -Id $process.Id -ErrorAction SilentlyContinue }
    $rng.Dispose()
    [Array]::Clear($bytes,0,$bytes.Length)
    $entered.Dispose()
}

