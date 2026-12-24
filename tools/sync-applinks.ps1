<#
.SYNOPSIS
把当前发行签名的 SHA-256 指纹同步到 App Links 的 assetlinks.json，并推送站点根仓。

.DESCRIPTION
Trakt 授权走的是已验证的 HTTPS App Link：
  https://fandouniuniune-prog.github.io/Shijie-site/trakt/callback/
Android 只会去域名根取证书指纹做比对，所以 /.well-known/assetlinks.json 必须
放在用户站点仓（fandouniuniune-prog.github.io），且指纹要和真正签包的证书完全一致。
换签名证书（重签迁移）后必须跑一次本脚本，否则 App Link 校验失败，Trakt 授权会
退化成本站回调页的「打开视界」按钮兜底。

.EXAMPLE
pwsh -NoProfile -File tools\sync-applinks.ps1 -DryRun
pwsh -NoProfile -File tools\sync-applinks.ps1 -PagesRepo H:\shijie-pages
#>
[CmdletBinding()]
param(
    [string]$Keystore,
    [string]$Alias,
    [string]$StorePass,
    [string]$PagesRepo = 'H:\shijie-pages',
    [string]$PackageName = 'com.freeplay.mobile',
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$propsPath = Join-Path $repoRoot 'keystore.properties'

# 1. 解析签名参数：命令行优先，其次 keystore.properties
$props = @{}
if (Test-Path $propsPath) {
    Get-Content $propsPath -Encoding UTF8 | Where-Object { $_ -match '=' -and $_ -notmatch '^\s*#' } | ForEach-Object {
        $kv = $_.Split('=', 2); $props[$kv[0].Trim()] = $kv[1].Trim()
    }
}
if (-not $Keystore) { $Keystore = $props['storeFile'] }
if (-not $Alias) { $Alias = $props['keyAlias'] }
if (-not $StorePass) { $StorePass = $props['storePassword'] }
if (-not $Keystore) { throw '找不到签名库路径：请传 -Keystore，或在 keystore.properties 里配置 storeFile' }
if (-not $Alias) { throw '找不到 keyAlias：请传 -Alias，或在 keystore.properties 里配置 keyAlias' }
if (-not $StorePass) { throw '找不到 storePassword：请传 -StorePass，或在 keystore.properties 里配置 storePassword' }

$keystorePath = if ([System.IO.Path]::IsPathRooted($Keystore)) { $Keystore } else { Join-Path $repoRoot $Keystore }
if (-not (Test-Path $keystorePath)) { throw "签名库不存在：$keystorePath" }

# 2. 读指纹
$keytool = Join-Path (Split-Path -Parent (Get-Command java -ErrorAction SilentlyContinue).Source) 'keytool.exe'
if (-not $keytool -or -not (Test-Path $keytool)) {
    $keytool = (Get-ChildItem 'D:\reverse-tools\jdk*\bin\keytool.exe' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
}
if (-not $keytool) { throw '找不到 keytool，请把 JDK 的 bin 目录加进 PATH' }

# keytool 的输出会随系统语言本地化，这里只依赖 ASCII 的 SHA256 行与 CN= 片段
$out = & $keytool -list -v -keystore $keystorePath -storepass $StorePass -alias $Alias 2>&1
if ($LASTEXITCODE -ne 0) { throw "keytool 读取失败：`n$($out -join "`n")" }

$line = $out | Select-String -Pattern 'SHA256:' | Select-Object -First 1
if (-not $line) { throw '未从 keytool 输出里读到 SHA256 指纹' }
$fingerprint = ($line.ToString() -replace '.*SHA256:\s*', '').Trim().ToUpperInvariant()
$dnMatch = [regex]::Match(($out -join "`n"), 'CN=[^\r\n]+')
$dn = if ($dnMatch.Success) { $dnMatch.Value.Trim() } else { '(未读取到主体名)' }

Write-Host "签名库 : $keystorePath" -ForegroundColor Cyan
Write-Host "别名   : $Alias" -ForegroundColor Cyan
Write-Host "主体   : $dn" -ForegroundColor Cyan
Write-Host "SHA256 : $fingerprint" -ForegroundColor Green

# 3. 生成 assetlinks.json
$assetlinks = @"
[
  {
    "relation": ["delegate_permission/common.handle_all_urls"],
    "target": {
      "namespace": "android_app",
      "package_name": "$PackageName",
      "sha256_cert_fingerprints": [
        "$fingerprint"
      ]
    }
  }
]
"@

$target = Join-Path $PagesRepo '.well-known\assetlinks.json'
Write-Host "目标   : $target" -ForegroundColor Cyan

if ($DryRun) {
    Write-Host "`n--- DryRun，未写入 ---" -ForegroundColor Yellow
    Write-Output $assetlinks
    return
}

New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
[System.IO.File]::WriteAllText($target, $assetlinks, (New-Object System.Text.UTF8Encoding($false)))

if (-not (Test-Path (Join-Path $PagesRepo '.git'))) {
    Write-Host "提示：$PagesRepo 不是 git 仓库，已只写文件，请自行部署。" -ForegroundColor Yellow
    return
}

Push-Location $PagesRepo
try {
    git add '.well-known/assetlinks.json'
    $diff = git status --porcelain
    if (-not $diff) {
        Write-Host 'assetlinks.json 无变化，跳过提交。' -ForegroundColor Yellow
    } else {
        git -c user.name='Koreplay Fork' -c user.email='fork@local' commit -m "chore(applinks): 同步发行签名 SHA-256（$($fingerprint.Substring(0,11))…）" | Out-Null
        git push origin main
        Write-Host '已提交并推送 assetlinks.json。' -ForegroundColor Green
    }
} finally {
    Pop-Location
}

Write-Host "`n验证地址：https://fandouniuniune-prog.github.io/.well-known/assetlinks.json" -ForegroundColor Cyan
Write-Host "设备侧复核：adb shell pm get-app-links com.freeplay.mobile" -ForegroundColor Cyan
