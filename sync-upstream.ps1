param(
    [switch]$BuildApk
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $RepoRoot

Write-Host "==> Fetching latest upstream/dev from homelessbrian/NuvioPlusIPTV..." -ForegroundColor Cyan
git fetch upstream dev
if ($LASTEXITCODE -ne 0) { throw "git fetch failed" }

$behind = (git rev-list --count HEAD..upstream/dev).Trim()
if ($behind -eq "0") {
    Write-Host "==> Already up to date with upstream/dev!" -ForegroundColor Green
    exit 0
}

Write-Host "==> Merging $behind new upstream commit(s) while preserving your custom fork features..." -ForegroundColor Yellow
git merge --no-edit upstream/dev
if ($LASTEXITCODE -ne 0) {
    Write-Host "==> Merge conflict detected! Resolve the conflicted files, commit, then rerun with -BuildApk." -ForegroundColor Red
    git status --short
    exit 1
}

Write-Host "==> Upstream merge succeeded cleanly!" -ForegroundColor Green

if ($BuildApk) {
    $env:CI_USE_DEBUG_SIGNING = "true"
    $env:NUVIO_GO = "C:\Users\arava\.gemini\antigravity\scratch\tools\go\bin\go.exe"
    Write-Host "==> Building updated APK..." -ForegroundColor Cyan
    .\gradlew.bat :app:assembleFullRelease --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
    Write-Host "==> APKs ready in app\build\outputs\apk\full\release\" -ForegroundColor Green
}
