<#
.SYNOPSIS
  Moves the SmarterTube mod (branch kamil/mod) onto the latest official SmartTube and builds the APK.

.DESCRIPTION
  1. git fetch upstream (yuliskov/SmartTube) and compare versions.
  2. Backup tag of the current mod (mod-backup-<version>-<date>), then rebase our commits onto
     upstream/master. On a conflict the rebase is aborted and the branch stays as it was.
  3. Submodules updated to what upstream pins (MediaServiceCore, SharedModules).
  4. Build :smarttubetv:assembleStkamilmodDebug with JDK 17 (signed with keystore.properties).
  5. -Install: adb install -r of the arm64 APK on the box (keeps settings and login).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1 -CheckOnly
  powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1
  powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1 -Install -Box 192.168.1.50
#>
param(
    [switch]$CheckOnly,      # only report whether a new official version exists
    [switch]$Install,        # install on the box after the build
    [string]$Box = "",       # box IP for adb connect (empty: use the device already connected)
    [switch]$Force,          # rebuild even when there is nothing new upstream
    [string]$Branch = "kamil/mod"
)

$ErrorActionPreference = "Stop"
$Repo = Split-Path -Parent $PSScriptRoot
$Jdk = "$env:USERPROFILE\.jdks\jdk-17.0.21+9"   # JDK 21 (Android Studio JBR) crashes D8 here
Set-Location $Repo

function Invoke-Git {
    & git @args
    if ($LASTEXITCODE -ne 0) { throw "git $args failed ($LASTEXITCODE)" }
}

function Get-Version([string]$Ref) {
    $gradle = & git show "${Ref}:smarttubetv/build.gradle"
    $line = $gradle | Select-String 'versionName "([^"]+)"' | Select-Object -First 1
    return $line.Matches[0].Groups[1].Value
}

if ((& git rev-parse --abbrev-ref HEAD) -ne $Branch) { throw "Switch to $Branch first (git checkout $Branch)." }
if (& git status --porcelain --untracked-files=no --ignore-submodules) { throw "Uncommitted changes in the repo: commit or stash them first." }

Write-Host "Fetching official SmartTube..."
Invoke-Git fetch upstream --quiet
$base = (& git merge-base HEAD upstream/master).Trim()
$behind = [int](& git rev-list --count "$base..upstream/master")
$ours = Get-Version $base
$theirs = Get-Version "upstream/master"
Write-Host "Mod is based on $ours, official is $theirs ($behind new commits)."

if ($CheckOnly) { if ($behind -gt 0) { exit 10 } else { exit 0 } }

if ($behind -gt 0) {
    $tag = "mod-backup-$ours-$(Get-Date -Format yyyyMMdd-HHmm)"
    Invoke-Git tag $tag
    Write-Host "Backup of the current mod: tag $tag"
    & git rebase upstream/master
    if ($LASTEXITCODE -ne 0) {
        $conflicts = & git diff --name-only --diff-filter=U
        & git rebase --abort
        Write-Host "CONFLICT while moving the mod onto $theirs. Nothing changed. Files:" -ForegroundColor Red
        $conflicts | ForEach-Object { Write-Host "  $_" }
        Write-Host "Resolve by hand (git rebase upstream/master) or ask Claude to do it."
        exit 2
    }
    Write-Host "Mod moved onto $theirs." -ForegroundColor Green
} elseif (-not $Force) {
    Write-Host "Nothing new upstream. Use -Force to rebuild anyway."
    if (-not $Install) { exit 0 }
}

Invoke-Git submodule update --init --recursive

if ($behind -gt 0 -or $Force) {
    Write-Host "Building..."
    $env:JAVA_HOME = $Jdk
    & .\gradlew.bat --no-daemon -q :smarttubetv:assembleStkamilmodDebug
    if ($LASTEXITCODE -ne 0) { throw "Build failed. The previous mod is in the backup tag; the branch is already moved." }
}

$apk = Get-ChildItem "smarttubetv\build\outputs\apk\stkamilmod\debug\*arm64-v8a.apk" | Sort-Object LastWriteTime | Select-Object -Last 1
Write-Host "APK: $($apk.FullName)" -ForegroundColor Green

if ($Install) {
    if ($Box) { & adb connect "${Box}:5555" | Out-Host }
    & adb install -r $apk.FullName
    if ($LASTEXITCODE -ne 0) { throw "adb install failed" }
    Write-Host "Installed on the box." -ForegroundColor Green
}
