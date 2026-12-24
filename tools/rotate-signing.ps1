<#
.SYNOPSIS
生成一把「干净主体名」的发行签名，并把 keystore.properties 指到新库（重签迁移用）。

.DESCRIPTION
背景：现有 release.jks 的主体名还带着早期痕迹（CN=Koreplay Fork），
本脚本用你自己的密码重新生成一把主体名干净的发行签名。

代价（务必先看懂）：
  * 签名换了 = 应用身份变了。所有已安装用户无法覆盖升级，只能卸载重装；
  * 所有插件包（.koreplugin）也要用新签名重打并重发，旧签名插件不被信任；
  * Trakt 的 App Link 校验依赖证书指纹，必须紧接着跑 tools\sync-applinks.ps1；
  * 备份文件（.korebackup）与站源不受签名影响，但卸载会清掉应用私有数据，
    外部目录 /sdcard/Shijie/ 下的站源与主题不受影响。

旧库会被归档到 keystore/archive/release-<时间戳>.jks，不会被直接覆盖。

.EXAMPLE
pwsh -NoProfile -File tools\rotate-signing.ps1 -StorePass '你的新口令' -KeyPass '你的新口令' -DryRun
pwsh -NoProfile -File tools\rotate-signing.ps1 -StorePass '你的新口令' -KeyPass '你的新口令' -SyncApplinks
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string]$StorePass,
    [string]$KeyPass,
    [string]$Alias = 'shijie',
    [string]$Dname = 'CN=Shijie, OU=Mobile, O=Shijie, L=Changzhou, ST=Jiangsu, C=CN',
    [string]$NewKeystore = 'keystore/release.jks',
    [switch]$SyncApplinks,
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $KeyPass) { $KeyPass = $StorePass }

$keystorePath = if ([System.IO.Path]::IsPathRooted($NewKeystore)) { $NewKeystore } else { Join-Path $repoRoot $NewKeystore }
$keystoreDir = Split-Path -Parent $keystorePath
$archiveDir = Join-Path $keystoreDir 'archive'

if ($StorePass.Length -lt 6) { throw 'Android 签名库口令至少 6 位' }

$keytool = Join-Path (Split-Path -Parent (Get-Command java -ErrorAction SilentlyContinue).Source) 'keytool.exe'
if (-not $keytool -or -not (Test-Path $keytool)) {
    $keytool = (Get-ChildItem 'D:\reverse-tools\jdk*\bin\keytool.exe' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
}
if (-not $keytool) { throw '找不到 keytool，请把 JDK 的 bin 目录加进 PATH' }

Write-Host "新签名库 : $keystorePath" -ForegroundColor Cyan
Write-Host "别名     : $Alias" -ForegroundColor Cyan
Write-Host "主体     : $Dname" -ForegroundColor Cyan

if ($DryRun) {
    Write-Host "`n--- DryRun，未生成 ---" -ForegroundColor Yellow
    if (Test-Path $keystorePath) { Write-Host "现有库会被归档到：$archiveDir\release-<时间戳>.jks" -ForegroundColor Yellow }
    return
}

# 1. 归档旧库
New-Item -ItemType Directory -Force -Path $keystoreDir | Out-Null
if (Test-Path $keystorePath) {
    New-Item -ItemType Directory -Force -Path $archiveDir | Out-Null
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $archived = Join-Path $archiveDir "release-$stamp.jks"
    Copy-Item -LiteralPath $keystorePath -Destination $archived
    Write-Host "旧库已归档：$archived" -ForegroundColor Green
    Remove-Item -LiteralPath $keystorePath -Force
}

# 2. 生成新库（PKCS12，RSA 4096，有效期约 27 年）
& $keytool -genkeypair `
    -keystore $keystorePath `
    -storetype PKCS12 `
    -alias $Alias `
    -keyalg RSA -keysize 4096 -sigalg SHA256withRSA `
    -validity 10000 `
    -dname $Dname `
    -storepass $StorePass -keypass $KeyPass 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'keytool -genkeypair 失败，请检查口令与 JDK 版本' }

# 3. 重写 keystore.properties（不入库，.gitignore 已排除）
$relative = [System.IO.Path]::GetRelativePath($repoRoot, $keystorePath).Replace('\', '/')
$props = @"
# 发行签名配置；本文件与 *.jks 都不入库，请自行离线备份。
# 生成时间：$(Get-Date -Format 'yyyy-MM-dd HH:mm')；主体：$Dname；alias：$Alias
storeFile=$relative
storePassword=$StorePass
keyAlias=$Alias
keyPassword=$KeyPass
"@
$propsPath = Join-Path $repoRoot 'keystore.properties'
Copy-Item -LiteralPath $propsPath -Destination "$propsPath.bak" -ErrorAction SilentlyContinue
[System.IO.File]::WriteAllText($propsPath, $props, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "keystore.properties 已更新（旧文件备份为 keystore.properties.bak）" -ForegroundColor Green

# 4. 打印指纹
$out = & $keytool -list -v -keystore $keystorePath -storepass $StorePass -alias $Alias 2>&1
$fpLine = $out | Select-String -Pattern 'SHA256:' | Select-Object -First 1
$fp = if ($fpLine) { ($fpLine.ToString() -replace '.*SHA256:\s*', '').Trim() } else { '(读取失败)' }
$ownerMatch = [regex]::Match(($out -join "`n"), 'CN=[^\r\n]+')
$owner = if ($ownerMatch.Success) { $ownerMatch.Value.Trim() } else { '(读取失败)' }
Write-Host "`n新证书主体：$owner" -ForegroundColor Green
Write-Host "新 SHA256  ：$($fp.Trim())" -ForegroundColor Green

if ($SyncApplinks) {
    Write-Host "`n同步 assetlinks.json …" -ForegroundColor Cyan
    & (Join-Path $PSScriptRoot 'sync-applinks.ps1')
}

Write-Host @'

接下来必须按顺序做完：
 1. 重新构建本体：:app-mobile:assembleUniversalRelease
 2. 重新打全部插件包（ui / java / python / node / quickjs / media3 / ijk / 扩展），版本号加一
 3. 发布市场与 Release（tools\publish-market.ps1 -Version x.y.z）
 4. 确认 assetlinks.json 已是新指纹（tools\sync-applinks.ps1，或上面 -SyncApplinks）
 5. 通知用户：旧签名版本无法覆盖升级，需要卸载重装；旧插件不兼容
 6. 把旧 release.jks 与旧口令离线留档——历史版本还能靠它修复
'@ -ForegroundColor Yellow
