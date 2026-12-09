<#
Kompiluje SmarterTube na boxie do kodu maszynowego (AOT, tryb "speed").
Po każdej instalacji/aktualizacji Android uruchamia aplikację przez interpreter + JIT, a pełną
kompilację robi dopiero w nocy, w bezczynności. Bez niej UI częściej się przycina.
Użycie:  powershell -ExecutionPolicy Bypass -File mod-tools\compile.ps1 [-Box <IP>] [-Package <pakiet>]
Trwa 1–2 minuty. Działająca aplikacja korzysta z nowego kodu po ponownym uruchomieniu.
#>
param(
    [string]$Box = "",
    [string]$Package = "app.smarttube.kamilmod"
)
$ErrorActionPreference = "Stop"
if ($Box) { & adb connect "${Box}:5555" | Out-Host }
Write-Host "Kompiluję $Package..." -ForegroundColor Cyan
& adb shell cmd package compile -m speed -f $Package
if ($LASTEXITCODE -ne 0) { throw "Kompilacja nieudana" }
& adb shell "dumpsys package dexopt | grep -A2 '\[$Package\]'"
Write-Host "Gotowe. Uruchom aplikację ponownie." -ForegroundColor Green
