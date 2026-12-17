# Developer-side builder. Creates a new runtime folder on D: (no DB/deployment changes).
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$root = 'D:\ClinicFlow-Releases'
if (-not (Test-Path -LiteralPath 'D:\' -PathType Container)) { throw 'D: is unavailable.' }
New-Item -ItemType Directory -Path $root -Force | Out-Null
if ((Get-Item -LiteralPath $root).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Release directory must not be a link.' }
$java = (Get-Command java -ErrorAction Stop).Source
$jarTool = (Get-Command jar -ErrorAction Stop).Source
$npm = (Get-Command npm.cmd -ErrorAction Stop).Source
$backend = Join-Path $repo 'clinic-backend'
$frontend = Join-Path $repo 'frontend'
$maven = Join-Path $backend 'mvnw.cmd'
if (-not (Test-Path -LiteralPath $maven -PathType Leaf)) { $maven = (Get-Command mvn.cmd -ErrorAction Stop).Source }
if (-not (Test-Path -LiteralPath (Join-Path $frontend 'node_modules') -PathType Container)) {
    throw 'Install frontend dependencies with npm ci (or npm install if no lockfile) before building.'
}
$tag = (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
$stage = Join-Path $root "build-$tag.partial"
$final = Join-Path $root "MediQueue-$tag"
New-Item -ItemType Directory -Path $stage | Out-Null
$server = Join-Path $stage 'server-build'
$release = Join-Path $stage 'release'
New-Item -ItemType Directory -Path (Join-Path $server 'src/main') -Force | Out-Null
New-Item -ItemType Directory -Path $release | Out-Null
# Only Java sources/pom are built. The developer's private application.properties, .env,
# test resources, Git files and database contents cannot enter the runtime artifact.
Copy-Item -LiteralPath (Join-Path $backend 'pom.xml') -Destination $server
Copy-Item -LiteralPath (Join-Path $backend 'src/main/java') -Destination (Join-Path $server 'src/main') -Recurse
$oldApi = [Environment]::GetEnvironmentVariable('VITE_API_BASE_URL','Process')
$oldMaven = [Environment]::GetEnvironmentVariable('MAVEN_OPTS','Process')
try {
    $env:VITE_API_BASE_URL = '/api'
    if (-not $env:MAVEN_OPTS) { $env:MAVEN_OPTS = '-Xms64m -Xmx384m' }
    Push-Location $frontend
    try {
        & $npm run build
        if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
    } finally { Pop-Location }
    if (-not (Test-Path -LiteralPath (Join-Path $frontend 'dist/index.html'))) { throw 'Frontend index missing.' }
    $web = Join-Path $release 'web'
    New-Item -ItemType Directory -Path $web | Out-Null
    Copy-Item -LiteralPath (Join-Path $frontend 'dist/index.html') -Destination $web
    Copy-Item -LiteralPath (Join-Path $frontend 'dist/assets') -Destination $web -Recurse
    Push-Location $server
    try {
        & $maven -f (Join-Path $server 'pom.xml') clean package '-Dmaven.test.skip=true'
        if ($LASTEXITCODE -ne 0) { throw 'Backend packaging failed.' }
    } finally { Pop-Location }
    $jars = @(Get-ChildItem -LiteralPath (Join-Path $server 'target') -File -Filter '*.jar' | Where-Object { $_.Name -notmatch '(-sources|-javadoc)\.jar$' })
    if ($jars.Count -ne 1) { throw 'Expected exactly one executable backend jar.' }
    $entries = @(& $jarTool tf $jars[0].FullName)
    if ($LASTEXITCODE -ne 0 -or $entries -notcontains 'BOOT-INF/classes/com/clinic/delivery/ClinicBootstrap.class' -or
        -not ($entries | Where-Object { $_ -like 'BOOT-INF/lib/spring-boot-*.jar' })) {
        throw 'Expected an executable Spring Boot jar with the local initializer.'
    }
    if ($entries | Where-Object { $_ -match '^BOOT-INF/classes/(application[^/]*\.(properties|ya?ml)|\.env[^/]*)$' }) {
        throw 'Unexpected private runtime configuration in the backend artifact.'
    }
    Copy-Item -LiteralPath $jars[0].FullName -Destination (Join-Path $release 'app.jar')
    # Explicit allowlist; never copy developer .env, source dumps, backups or node_modules.
    $db = Join-Path $release 'database'
    New-Item -ItemType Directory -Path $db | Out-Null
    Copy-Item -LiteralPath (Join-Path $repo 'clinic_schema.sql') -Destination (Join-Path $db 'base_schema.sql')
    foreach ($name in @('004_prescriptions.sql','005_appointments.sql','006_billing.sql','007_account_sessions.sql')) {
        Copy-Item -LiteralPath (Join-Path $repo "database/$name") -Destination $db
    }
    foreach ($name in @('Start-MediQueue.ps1','Start-MediQueue.cmd','Check-MediQueueRelease.ps1','Initialize-ClinicDatabase.ps1','Initialize-ClinicDatabase.cmd','Backup-ClinicFlow.ps1','Test-ClinicFlowRestore.ps1','MEDIQUEUE-USER-MANUAL.md','DELIVERY-GUIDE.md','CLINIC-OPERATIONS.md')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination $release
    }
    $commit = (& git -C $repo rev-parse HEAD 2>$null)
    if ($LASTEXITCODE -ne 0) { $commit = 'unavailable' }
    $dirty = @(& git -C $repo status --porcelain 2>$null).Count -gt 0
    @("MediQueue local release","Built: $(Get-Date -Format o)","Source HEAD: $commit","Uncommitted changes included: $dirty","Requires Java 21 and PostgreSQL 17+; no Node/Maven needed to run.") | Set-Content -LiteralPath (Join-Path $release 'BUILD-INFO.txt') -Encoding UTF8
    $hashes = Get-ChildItem -LiteralPath $release -Recurse -File | Sort-Object FullName | ForEach-Object {
        $relative = $_.FullName.Substring($release.Length+1).Replace('\','/')
        "$( (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant() )  $relative"
    }
    $hashes | Set-Content -LiteralPath (Join-Path $release 'SHA256SUMS.txt') -Encoding ASCII
    Move-Item -LiteralPath $release -Destination $final
    Write-Host "Release ready: $final"
    Write-Host 'Build only; run the standalone acceptance checklist before distribution.'
} finally {
    [Environment]::SetEnvironmentVariable('VITE_API_BASE_URL',$oldApi,'Process')
    [Environment]::SetEnvironmentVariable('MAVEN_OPTS',$oldMaven,'Process')
    # Retain a failed build for evidence; remove only our own successfully completed staging directory.
    if (Test-Path -LiteralPath $final -PathType Container) { Remove-Item -LiteralPath $stage -Recurse -Force }
    else { Write-Host "Incomplete build retained: $stage" }
}
