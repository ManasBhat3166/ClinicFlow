# Single-computer local demonstration. Run from any working directory.
[CmdletBinding()]
param(
    [ValidatePattern('^[a-zA-Z0-9_]+$')][string]$Database = 'clinic_db',
    [string]$DbUser = 'postgres',
    [switch]$Test
)
$ErrorActionPreference = 'Stop'
if ($Test -and $Database -notin @('clinicflow_phase8_test','clinicflow_phase9_test')) { throw 'Tests require -Database clinicflow_phase8_test or clinicflow_phase9_test with -Test.' }
$backend = Join-Path (Split-Path -Parent $PSScriptRoot) 'clinic-backend'
if (-not (Test-Path -LiteralPath (Join-Path $backend 'pom.xml'))) { throw 'Run the script from the installed ClinicFlow ops directory.' }
$keys = @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD','JWT_SECRET','APP_JWT_EXPIRATION','SPRING_JPA_HIBERNATE_DDL_AUTO','SPRING_JPA_SHOW_SQL','SERVER_ADDRESS','APP_CORS_ALLOWED_ORIGINS','SERVER_ERROR_INCLUDE_MESSAGE','MAVEN_OPTS')
$previous = @{}
foreach ($key in $keys) { $previous[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
$entered = Read-Host 'PostgreSQL password' -AsSecureString
$bytes = New-Object byte[] 64
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $rng.GetBytes($bytes)
    $env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/$Database"
    $env:SPRING_DATASOURCE_USERNAME = $DbUser
    $env:SPRING_DATASOURCE_PASSWORD = [System.Net.NetworkCredential]::new('', $entered).Password
    $env:JWT_SECRET = [Convert]::ToBase64String($bytes)
    $env:APP_JWT_EXPIRATION = '28800000'
    $env:SPRING_JPA_HIBERNATE_DDL_AUTO = 'none'
    $env:SPRING_JPA_SHOW_SQL = 'false'
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:APP_CORS_ALLOWED_ORIGINS = 'http://localhost:5173,http://127.0.0.1:5173,http://localhost:4173,http://127.0.0.1:4173'
    $env:SERVER_ERROR_INCLUDE_MESSAGE = 'never'
    if (-not $env:MAVEN_OPTS) { $env:MAVEN_OPTS = '-Xms64m -Xmx384m' }
    Push-Location $backend
    try {
        $maven = if (Test-Path -LiteralPath '.\mvnw.cmd') { '.\mvnw.cmd' } else { (Get-Command 'mvn' -ErrorAction Stop).Source }
        if ($Test) { & $maven clean test '-DargLine=-Xms64m -Xmx512m' }
        else { & $maven spring-boot:run '-Dspring-boot.run.jvmArguments=-Xms64m -Xmx512m' }
        if ($LASTEXITCODE -ne 0) { throw "Maven exited with code $LASTEXITCODE." }
    } finally { Pop-Location }
} finally {
    foreach ($key in $keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
    $rng.Dispose()
    [Array]::Clear($bytes,0,$bytes.Length)
    $entered.Dispose()
}
