#requires -Version 5.1
<#
    打包 Android APK。

      1. 把 ..\web\** 同步到 app\src\main\assets\web\
      2. 写 local.properties（SDK 路径）
      3. 调 gradle 出包

    用法：
        powershell -ExecutionPolicy Bypass -File build-apk.ps1
        powershell -ExecutionPolicy Bypass -File build-apk.ps1 -Release
#>
param(
    [string]$SdkDir   = "D:\android-sdk",
    [string]$GradleDir = "D:\tools\gradle-8.7",
    [switch]$Release
)

$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Split-Path -Parent $here
$webSrc = Join-Path $repoRoot "web"
$webDst = Join-Path $here "app\src\main\assets\web"

if (!(Test-Path $webSrc)) { throw "web/ not found: $webSrc" }

Write-Host "== sync web -> assets =="
$null = New-Item -ItemType Directory -Path $webDst -Force
# _ico 是开发期做图标用的临时页面/素材，不进 APK
robocopy $webSrc $webDst /MIR /XD "_ico" /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy failed: $LASTEXITCODE" }

Write-Host "== local.properties =="
$sdkEsc = $SdkDir -replace '\\', '\\'
"sdk.dir=$sdkEsc" | Set-Content (Join-Path $here "local.properties") -Encoding ASCII

Write-Host "== gradle =="
$env:ANDROID_HOME = $SdkDir
$env:ANDROID_SDK_ROOT = $SdkDir
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.20.8-hotspot"

$task = if ($Release) { "assembleRelease" } else { "assembleDebug" }
Push-Location $here
try {
    & (Join-Path $GradleDir "bin\gradle.bat") $task --no-daemon --console=plain
    if ($LASTEXITCODE -ne 0) { throw "gradle exited with $LASTEXITCODE" }
} finally {
    Pop-Location
}

$apkDir = Join-Path $here "app\build\outputs\apk"
Get-ChildItem $apkDir -Recurse -Filter *.apk | ForEach-Object {
    "APK: $($_.FullName)  ({0:N1} MB)" -f ($_.Length / 1MB)
}
