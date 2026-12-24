# 人工补发插件市场：把构建产物作为市场仓的 Release 资产发布，并改写 catalog.json。
#
# 平时的同步不靠这个脚本：主仓发完 Release 后，市场仓的 sync-from-main 工作流会自己来取。
# 这里用于市场侧工作流失败、或需要回滚时人工补一版。
#
# 前置：本体版本号已升到同一版（app-mobile/build.gradle 的 versionName 与
# tools/plugin-api/versions.json 的 hostVersion），并已成功打出 release 产物。
#
# 用法：
#   .\tools\publish-market.ps1 -Version 1.0.9 -DryRun     # 只看会改什么
#   .\tools\publish-market.ps1 -Version 1.0.9            # 真发布（提交 catalog + 打标签 + 推 + 上传资产）
#
# 包体不再提交进市场仓 git：它们在市场仓的 release: market-<版本> 资产里，
# 目录地址形如 https://github.com/fandouniuniune-prog/Shijie-market/releases/download/market-<版本>/<文件>。

[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Version,
    [string]$MarketRepo = 'H:\Koreplay-market',
    [string]$Apk = 'H:\Koreplay\app-mobile\build\outputs\apk\universal\release\Shijie_Mobile_release-universal.apk',
    [string]$PluginsDir = 'H:\Koreplay\app-mobile\build\outputs\mobile-plugins\universalRelease',
    [string]$VersionsFile = 'H:\Koreplay\tools\plugin-api\versions.json',
    [string]$Python = 'C:\Users\Administrator\AppData\Local\Programs\Python\Python310\python.exe',
    [string]$BaseUrl = 'https://github.com/fandouniuniune-prog/Shijie-market/releases/download',
    [string]$Tag,
    [string]$Message,
    [switch]$DryRun,
    [switch]$NoPush
)

$ErrorActionPreference = 'Stop'
if (-not $Tag) { $Tag = "market-$Version" }
if (-not $Message) { $Message = "release: 视界 $Version（$Tag）" }

$publishPy = Join-Path $PSScriptRoot 'publish-market.py'
if (-not (Test-Path $publishPy)) { throw "找不到 $publishPy" }
if (-not (Test-Path $Apk)) { throw "找不到本体 APK：$Apk（先跑 assembleUniversalRelease）" }

# 待上传的包放在市场仓外面，避免被 git add 带进提交
$stage = Join-Path (Split-Path $MarketRepo -Parent) '_market-assets'
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }

$pyArgs = @(
    $publishPy, '--version', $Version, '--market-repo', $MarketRepo,
    '--apk', $Apk, '--plugins-dir', $PluginsDir,
    '--versions-file', $VersionsFile, '--base-url', $BaseUrl, '--tag', $Tag,
    '--release-assets', '--stage-dir', $stage
)
if ($DryRun) { $pyArgs += '--dry-run' }

& $Python @pyArgs
$code = $LASTEXITCODE
if ($code -ne 0) {
    throw "publish-market.py 退出码 $code，未改动市场仓"
}
if ($DryRun) { Write-Host "`n[dry-run] 未改动市场仓、未提交、未上传。" -ForegroundColor Yellow; return }

$assets = @()
if (Test-Path $stage) { $assets = @(Get-ChildItem -LiteralPath $stage -File | ForEach-Object { $_.FullName } | Sort-Object) }

Push-Location $MarketRepo
try {
    $changed = git status --porcelain
    if (-not $changed) {
        Write-Host "市场仓无 catalog 变更，跳过提交。" -ForegroundColor Yellow
    } else {
        git add catalog.json
        git -c user.name="github-actions[bot]" -c user.email="41898282+github-actions[bot]@users.noreply.github.com" commit -m $Message | Out-Host
        Write-Host "已提交 catalog.json"
    }

    $existing = git tag -l $Tag
    if ($existing) {
        Write-Host "标签 $Tag 已存在，跳过打标签（确认它指向最新提交！）。" -ForegroundColor Yellow
    } else {
        git tag -a $Tag -m "视界 插件市场 $Tag（本体 $Version）"
        Write-Host "已打标签 $Tag"
    }

    if ($NoPush) {
        Write-Host "`n-NoPush：已在本地提交并打标签，未推送、未上传资产。" -ForegroundColor Yellow
    } else {
        git push origin main | Out-Host
        git push origin $Tag | Out-Host
        Write-Host "已推送 main 与 $Tag"

        if ($assets.Count -gt 0) {
            $gh = Get-Command gh -ErrorAction SilentlyContinue
            if (-not $gh) {
                Write-Warning "没找到 gh，包体还没上传；手工补：gh release create $Tag <文件...> --repo fandouniuniune-prog/Shijie-market"
            } else {
                $notes = Join-Path $stage 'release-notes.md'
                "视界插件市场 $Tag（本体 $Version）" | Set-Content -LiteralPath $notes -Encoding utf8
                & $gh.Source release create $Tag @assets --repo "fandouniuniune-prog/Shijie-market" `
                    --title "视界 插件市场 $Tag" --notes-file $notes
                if ($LASTEXITCODE -ne 0) { throw "gh release create 失败（资产未上传，catalog 已指向它们，需要补传）" }
                Write-Host "已上传 $($assets.Count) 个资产到 $Tag"
            }
        } else {
            Write-Host "本次没有新包（只有 catalog 变化）"
        }
    }
} finally {
    Pop-Location
}

Write-Host @"

发布完成：本体 $Version
  目录（钉标签）：https://raw.githubusercontent.com/fandouniuniune-prog/Shijie-market/$Tag/catalog.json
  目录（跟随 main）：https://raw.githubusercontent.com/fandouniuniune-prog/Shijie-market/main/catalog.json
  资产目录：$BaseUrl/$Tag/
"@ -ForegroundColor Green
