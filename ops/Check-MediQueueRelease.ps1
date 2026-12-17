# Run while the standalone release is already started. No login or DB writes.
[CmdletBinding()]
param(
    [ValidateRange(1024,65535)][int]$Port=8080,
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Za-z0-9_]{1,63}$')][string]$ExpectedDatabase
)
$ErrorActionPreference='Stop'
$base="http://127.0.0.1:$Port"
$health=Invoke-RestMethod -Uri "$base/api/health" -TimeoutSec 5
if ($health.status -ne 'UP' -or $health.database -ne 'CONNECTED' -or $health.databaseName -ne $ExpectedDatabase) { throw 'Health/database check failed.' }
Write-Host "PASS: connected to expected database $ExpectedDatabase"
$pages=@('/','/login','/patients','/doctors','/appointments','/queue','/visits','/billing','/reports','/staff','/settings','/waiting-room')
foreach ($page in $pages) {
    $response=Invoke-WebRequest -Uri "$base$page" -UseBasicParsing -TimeoutSec 5
    if ($response.StatusCode -ne 200 -or $response.Content -notmatch '<div id="root"' -or $response.Content -notmatch 'MediQueue') { throw "SPA deep link failed: $page" }
}
Write-Host 'PASS: all 12 browser routes serve application shell (authorization is enforced on API requests)'
$index=(Invoke-WebRequest -Uri "$base/index.html" -UseBasicParsing -TimeoutSec 5).Content
$assets=[regex]::Matches($index,'(?:src|href)="(/assets/[^"]+)"')
if ($assets.Count -lt 2) { throw 'Missing built frontend assets.' }
foreach ($asset in $assets) {
    $res=Invoke-WebRequest -Uri ($base+$asset.Groups[1].Value) -UseBasicParsing -TimeoutSec 5
    if ($res.StatusCode -ne 200 -or $res.Headers['Content-Type'] -match 'text/html') { throw "Asset request failed: $($asset.Groups[1].Value)" }
}
Write-Host 'PASS: hashed frontend assets served'
foreach ($path in @('/api/clinics/1','/api/staff','/api/reports','/api/patients/clinic/1','/api/not-a-real-route')) {
    $status=0
    try {
        $response=Invoke-WebRequest -Uri "$base$path" -UseBasicParsing -TimeoutSec 5
        $status=[int]$response.StatusCode
    } catch {
        if ($null -ne $_.Exception.Response) { $status=[int]$_.Exception.Response.StatusCode }
        else { throw }
    }
    if ($status -ne 401) { throw "Unauthenticated API route expected 401: $path (got $status)" }
}
Write-Host 'PASS: unauthenticated APIs and unknown protected API path return 401, not SPA HTML'
Write-Host 'Release HTTP smoke check passed. Continue with the named-role interactive acceptance tests.'
