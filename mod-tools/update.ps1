<#
.SYNOPSIS
  Przenosi moda SmarterTube (gałąź kamil/mod) na najnowszy oficjalny SmartTube i buduje APK.

.DESCRIPTION
  1. git fetch upstream (yuliskov/SmartTube) i porównanie wersji.
  2. Tag z kopią obecnego moda (mod-backup-<wersja>-<data>), potem rebase naszych commitów na
     upstream/master. Przy konflikcie rebase jest wycofywany i gałąź zostaje bez zmian.
  3. Submoduły ustawiane tak, jak wskazuje upstream (MediaServiceCore, SharedModules).
  4. Build :smarttubetv:assembleStkamilmodDebug na JDK 17 (podpis z keystore.properties).
  5. -Install: adb install -r APK armeabi-v7a na boxie (system boxa jest 32-bitowy) (zostają ustawienia i logowanie).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1 -CheckOnly
  powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1
  powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1 -Install -Box 192.168.1.50
#>
param(
    [switch]$CheckOnly,      # tylko sprawdź, czy jest nowa oficjalna wersja
    [switch]$Install,        # po buildzie zainstaluj na boxie
    [string]$Box = "",       # IP boxa do adb connect (puste: urządzenie już podłączone)
    [switch]$Force,          # buduj nawet bez nowej wersji
    [string]$Branch = "kamil/mod"
)

$ErrorActionPreference = "Stop"
$Repo = Split-Path -Parent $PSScriptRoot
$Jdk = "$env:USERPROFILE\.jdks\jdk-17.0.21+9"   # na JDK 21 (JBR z Android Studio) D8 się wysypuje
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

if ((& git rev-parse --abbrev-ref HEAD) -ne $Branch) { throw "Najpierw przełącz się na $Branch (git checkout $Branch)." }
if (& git status --porcelain --untracked-files=no --ignore-submodules) { throw "W repo są niezacommitowane zmiany: najpierw commit albo stash." }

Write-Host "Pobieram oficjalny SmartTube..."
Invoke-Git fetch upstream --quiet
$base = (& git merge-base HEAD upstream/master).Trim()
$behind = [int](& git rev-list --count "$base..upstream/master")
$ours = Get-Version $base
$theirs = Get-Version "upstream/master"
Write-Host "Mod stoi na $ours, oficjalna wersja to $theirs (nowych commitów: $behind)."

if ($CheckOnly) { if ($behind -gt 0) { exit 10 } else { exit 0 } }

if ($behind -gt 0) {
    $tag = "mod-backup-$ours-$(Get-Date -Format yyyyMMdd-HHmm)"
    Invoke-Git tag $tag
    Write-Host "Kopia obecnego moda: tag $tag"
    & git rebase upstream/master
    if ($LASTEXITCODE -ne 0) {
        $conflicts = & git diff --name-only --diff-filter=U
        & git rebase --abort
        Write-Host "KONFLIKT przy przenoszeniu moda na $theirs. Nic nie zostało zmienione. Pliki:" -ForegroundColor Red
        $conflicts | ForEach-Object { Write-Host "  $_" }
        Write-Host "Rozwiąż ręcznie (git rebase upstream/master) albo poproś Claude."
        exit 2
    }
    Write-Host "Mod przeniesiony na $theirs." -ForegroundColor Green
} elseif (-not $Force) {
    Write-Host "Brak nowej wersji. -Force buduje mimo to."
    if (-not $Install) { exit 0 }
}

Invoke-Git submodule update --init --recursive

# MOD: własne poprawki w submodułach (mod-tools/patches/<Submoduł>-*.patch); pomija już nałożone
foreach ($p in Get-ChildItem "mod-tools\patches\*.patch" -ErrorAction SilentlyContinue) {
    $sub = $p.Name.Split('-')[0]
    & git -C $sub apply --check -R $p.FullName 2>$null
    if ($LASTEXITCODE -ne 0) {
        & git -C $sub apply $p.FullName
        if ($LASTEXITCODE -ne 0) { throw "Nie nałożyłem łatki $($p.Name): upstream zmienił ten plik." }
        Write-Host "Łatka: $($p.Name)"
    }
}

if ($behind -gt 0 -or $Force) {
    Write-Host "Buduję..."
    $env:JAVA_HOME = $Jdk
    & .\gradlew.bat --no-daemon -q :smarttubetv:assembleStkamilmodDebug
    if ($LASTEXITCODE -ne 0) { throw "Build nieudany. Poprzedni mod jest w tagu z kopią; gałąź jest już przeniesiona." }
}

$apk = Get-ChildItem "smarttubetv\build\outputs\apk\stkamilmod\debug\*armeabi-v7a.apk" | Sort-Object LastWriteTime | Select-Object -Last 1
Write-Host "APK: $($apk.FullName)" -ForegroundColor Green

if ($Install) {
    if ($Box) { & adb connect "${Box}:5555" | Out-Host }
    & adb install -r $apk.FullName
    if ($LASTEXITCODE -ne 0) { throw "adb install nieudany" }
    Write-Host "Zainstalowano na boxie." -ForegroundColor Green
}
