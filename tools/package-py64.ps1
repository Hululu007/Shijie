# python64 release 打包，产物按版本和架构命名后放到根目录 dist。
#
#   .\tools\package-py64.ps1                  # 构建 + 归档
#   .\tools\package-py64.ps1 -NoBuild         # 跳过构建，直接归档已有产物
#   .\tools\package-py64.ps1 -JavaHome C:\path\to\jdk
#
param(
    [string]$JavaHome = "",
    [switch]$NoBuild
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

if (-not $JavaHome) {
    $candidates = @($env:JAVA_HOME, (Join-Path $env:USERPROFILE ".jdks\jbr-17.0.14"))
    foreach ($c in $candidates) {
        if ($c -and (Test-Path (Join-Path $c "bin\java.exe"))) { $JavaHome = $c; break }
    }
}
if (-not $JavaHome) { throw "找不到 JDK，用 -JavaHome 指定" }
$env:JAVA_HOME = $JavaHome

if (-not $NoBuild) {
    $gradleArgs = @(":app-mobile:assemblePython64Release", "--console=plain")
    # jsonpath 只有源码包，Chaquopy 不能现编，走本地 wheel 目录
    $wheelDir = Join-Path $root "build\pywheels"
    if (Test-Path $wheelDir) { $gradleArgs += "-PpyWheelDir=$wheelDir" }
    & (Join-Path $root "gradlew.bat") @gradleArgs
    if ($LASTEXITCODE -ne 0) { throw "构建失败，退出码 $LASTEXITCODE" }
}

$apk = Join-Path $root "app-mobile\build\outputs\apk\python64\release\Koreplay_Mobile_release-python64.apk"
if (-not (Test-Path $apk)) { throw "找不到产物: $apk" }

$versionName = (Select-String -Path (Join-Path $root "app-mobile\build.gradle") -Pattern "versionName\s+'([^']+)'" |
    Select-Object -First 1).Matches[0].Groups[1].Value
if (-not $versionName) { throw "读不到 versionName" }

$dist = Join-Path $root "dist"
New-Item -ItemType Directory -Path $dist -Force | Out-Null
$out = Join-Path $dist "Koreplay_Mobile_${versionName}_python64_arm64-v8a_release.apk"
if (Test-Path $out) { Remove-Item $out -Force }
Copy-Item $apk $out

if (-not (Test-Path (Join-Path $root "keystore.properties"))) {
    Write-Warning "keystore.properties 缺失，dist 里的包未签名"
}

$size = [math]::Round((Get-Item $out).Length / 1MB, 1)
Write-Output "产物: $out ($size MB)"
