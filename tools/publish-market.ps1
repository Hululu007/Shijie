# 发布插件市场：把构建产物同步进市场仓、把目录地址钉到 market-<版本> 标签、提交并打标签推送。
#
# 前置：先把本体版本号升到同一版（app-mobile/build.gradle 的 versionName 与
# tools/plugin-api/versions.json 的 hostVersion），并已成功打出 release 产物。
#
# 用法：
#   .\tools\publish-market.ps1 -Version 1.0.4 -DryRun     # 只看会改什么
#   .\tools\publish-market.ps1 -Version 1.0.4            # 真发布
#
# 立刻生效：把设备里的市场源换成
#   https://raw.githubusercontent.com/fandouniuniune-prog/Koreplay-market/market-<版本>/catalog.json
# 不换源的客户端继续用 .../main/catalog.json，等代理缓存过期（实测 20 分钟量级）。

[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Version,
    [string]$MarketRepo = 'H:\Koreplay-market',
    [string]$Apk = 'H:\Koreplay\app-mobile\build\outputs\apk\universal\release\Free_Mobile_release-universal.apk',
    [string]$PluginsDir = 'H:\Koreplay\app-mobile\build\outputs\mobile-plugins\universalRelease',
    [string]$VersionsFile = 'H:\Koreplay\tools\plugin-api\versions.json',
    [string]$Python = 'C:\Users\Administrator\AppData\Local\Programs\Python\Python310\python.exe',
    [string]$Tag,
    [string]$Message,
    [switch]$DryRun,
    [switch]$NoPush
)

$ErrorActionPreference = 'Stop'
if (-not $Tag) { $Tag = "market-$Version" }
if (-not $Message) { $Message = "release: 本体 $Version" }

$publishPy = Join-Path $PSScriptRoot 'publish-market.py'
if (-not (Test-Path $publishPy)) { throw "找不到 $publishPy" }
if (-not (Test-Path $Apk)) { throw "找不到本体 APK：$Apk（先跑 assembleUniversalRelease）" }

$pyArgs = @(
    $publishPy, '--version', $Version, '--market-repo', $MarketRepo,
    '--apk', $Apk, '--plugins-dir', $PluginsDir,
    '--versions-file', $VersionsFile, '--tag', $Tag
)
if ($DryRun) { $pyArgs += '--dry-run' }

& $Python @pyArgs
$code = $LASTEXITCODE
if ($code -ne 0) {
    throw "publish-market.py 退出码 $code，未改动市场仓"
}
if ($DryRun) { Write-Host "`n[dry-run] 未改动市场仓、未提交。" -ForegroundColor Yellow; return }

Push-Location $MarketRepo
try {
    $changed = git status --porcelain
    if (-not $changed) {
        Write-Host "市场仓无变更，跳过提交。" -ForegroundColor Yellow
    } else {
        git add -A
        git -c user.name="Koreplay Fork" -c user.email="fork@local" commit -m $Message | Out-Host
    }

    $existing = git tag -l $Tag
    if ($existing) {
        Write-Host "标签 $Tag 已存在，跳过打标签（确认它指向最新提交！）。" -ForegroundColor Yellow
    } else {
        git tag -a $Tag -m "Free 插件市场 $Tag（本体 $Version）"
        Write-Host "已打标签 $Tag"
    }

    if ($NoPush) {
        Write-Host "`n-NoPush：已在本地提交并打标签，未推送。" -ForegroundColor Yellow
    } else {
        git push origin main | Out-Host
        git push origin $Tag | Out-Host
        Write-Host "已推送 main 与 $Tag"
    }
} finally {
    Pop-Location
}

Write-Host @"

发布完成：本体 $Version
  目录（钉标签）：https://raw.githubusercontent.com/fandouniuniune-prog/Koreplay-market/$Tag/catalog.json
  目录（跟随 main）：https://raw.githubusercontent.com/fandouniuniune-prog/Koreplay-market/main/catalog.json
  设备立刻生效：把市场源改成上面的钉标签地址，然后重启应用。
"@ -ForegroundColor Green
