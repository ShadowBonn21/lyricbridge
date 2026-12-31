# Builds the APK and runs offline regression checks (no device/network needed).
$ErrorActionPreference = "Stop"
$ROOT = $PSScriptRoot
$JDK = "C:\Program Files\Android\Android Studio\jbr\bin"
$PLAT = "C:\Users\Administrator\AppData\Local\Android\Sdk\platforms\android-35\android.jar"

& powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $ROOT "build.ps1")
if ($LASTEXITCODE -ne 0) { throw "build failed" }

New-Item -ItemType Directory -Force -Path (Join-Path $ROOT "testout") | Out-Null
$ErrorActionPreference = "Continue"
& "$JDK\javac.exe" -encoding UTF-8 -source 11 -target 11 -nowarn `
    -classpath "$ROOT\build\classes;$PLAT" -d "$ROOT\testout" `
    "$ROOT\test\com\lyricbridge\app\CoreTest.java" 2>&1 | ForEach-Object { Write-Host $_ }
$code = $LASTEXITCODE
$ErrorActionPreference = "Stop"
if ($code -ne 0) { throw "test compile failed" }

& "$JDK\java.exe" -cp "$ROOT\build\classes;$ROOT\testout;$PLAT" com.lyricbridge.app.CoreTest
if ($LASTEXITCODE -ne 0) { throw "core tests failed" }
