<#
.SYNOPSIS
  把本地构建出的插件包与本体 APK 汇总成 schemaVersion 1 的插件市场目录（catalog.json）。

.DESCRIPTION
  宿主「插件市场」只认 JSON 目录源，不含任何写死的上游地址。这个脚本把
  app-mobile/build/outputs 下的产物整理成可直接托管的目录：

    <输出目录>/catalog.json
    <输出目录>/<pluginId>/<abi>/<pluginId>-<abi>.koreplugin   （下载地址相对于 catalog.json）

  版本号取自 tools/plugin-api/versions.json，SHA-256 与体积按实际文件计算，
  因此目录里的每个条目都能通过宿主下载后的完整性校验。

.EXAMPLE
  pwsh tools/build-plugin-market.ps1
  pwsh tools/build-plugin-market.ps1 -BaseUrl https://example.com/free-market/
#>
[CmdletBinding()]
param(
    # 产物根目录：插件包按 <id>/<abi>/ 存放，与 Gradle 输出一致
    [string]$Source = "app-mobile/build/outputs/mobile-plugins/universalRelease",
    [string]$Apk = "app-mobile/build/outputs/apk/universal/release/Shijie_Mobile_release-universal.apk",
    [string]$VersionsFile = "tools/plugin-api/versions.json",
    [string]$Output = "",
    [string]$MarketName = "Free 插件市场",
    [string]$MarketDescription = "Free 本体与官方签名插件的自建市场目录",
    # 留空表示下载地址写成相对路径（catalog.json 与包目录放在同一站点根）
    [string]$BaseUrl = "",
    [string]$IconBase = "",
    # 目录内置的加速线路，格式 "名称=前缀"，如 "gh-proxy.com=https://gh-proxy.com/"。
    # 写进 catalog.json 的 mirrors 后，宿主会在市场里直接列出可选线路，用户不必改地址。
    [string[]]$Mirrors = @(),
    # 平铺布局：包统一命名 <id>-<abi>.koreplugin 放在同一层，适合 GitHub Release 资产这类不支持子目录的托管
    [switch]$FlatUrls,
    # 只生成 catalog.json，不复制包（用于为同一批产物生成不同下载前缀的目录）
    [switch]$CatalogOnly
)

$ErrorActionPreference = "Stop"

function Resolve-RepoPath([string]$Path) {
    if ([System.IO.Path]::IsPathRooted($Path)) { return $Path }
    return Join-Path (Split-Path -Parent $PSScriptRoot) $Path
}

$sourceDir = Resolve-RepoPath $Source
$apkPath = Resolve-RepoPath $Apk
$versionsPath = Resolve-RepoPath $VersionsFile
if ([string]::IsNullOrWhiteSpace($Output)) { $Output = $sourceDir } else { $Output = Resolve-RepoPath $Output }

foreach ($required in @($sourceDir, $versionsPath)) {
    if (-not (Test-Path -LiteralPath $required)) { throw "找不到构建产物或版本文件：$required" }
}

$versions = Get-Content -LiteralPath $versionsPath -Raw -Encoding UTF8 | ConvertFrom-Json

# 插件显示名（宿主插件中心一致的说法）；未列出的按 pluginId 显示
$titles = [ordered]@{
    ui            = "界面插件"
    media3        = "Media3 播放内核"
    ijk           = "IJK 播放内核"
    python        = "Python 运行时"
    node          = "Node.js 运行时"
    quickjs       = "QuickJS 运行时"
    java          = "Java 运行时"
    demo          = "计算器 Demo"
    zhuiju        = "追剧"
    nodeprojects  = "Node.js 项目"
    webpages      = "网页"
}
$descriptions = [ordered]@{
    ui            = "首页、设置与播放界面"
    media3        = "ExoPlayer/Media3 解码与播放"
    ijk           = "IJKPlayer 解码与播放"
    python        = "Chaquopy Python 运行时与依赖"
    node          = "嵌入式 Node.js 运行时"
    quickjs       = "QuickJS 脚本引擎"
    java          = "Java 脚本引擎"
    demo          = "独立扩展示例：表达式计算"
    zhuiju        = "追剧推荐、追更周历与剧评"
    nodeprojects  = "Node.js 项目导入、依赖安装与运行"
    webpages      = "从底部导航浏览网页，支持媒体资源与播放"
}

function Get-VersionTable($node) {
    $table = @{}
    if ($null -eq $node) { return $table }
    foreach ($prop in $node.PSObject.Properties) { $table[$prop.Name] = $prop.Value }
    return $table
}

$pluginVersions = Get-VersionTable $versions.plugins
$extensionVersions = Get-VersionTable $versions.extensions

function Get-JoinBase([string]$root, [string]$relative) {
    $clean = $relative.TrimStart('/', '\')
    if ([string]::IsNullOrWhiteSpace($root)) { return $clean }
    if (-not $root.EndsWith('/')) { $root = "$root/" }
    return "$root$clean"
}

if (-not (Test-Path -LiteralPath $Output)) { New-Item -ItemType Directory -Force -Path $Output | Out-Null }

$entries = New-Object System.Collections.ArrayList
$summary = New-Object System.Collections.ArrayList

$all = [ordered]@{}
foreach ($key in $pluginVersions.Keys) { $all[$key] = $pluginVersions[$key] }
foreach ($key in $extensionVersions.Keys) { $all[$key] = $extensionVersions[$key] }

foreach ($id in $all.Keys) {
    $versionNode = $all[$id]
    $versionMap = @{}
    if ($versionNode -and $versionNode.versions) {
        foreach ($prop in $versionNode.versions.PSObject.Properties) { $versionMap[$prop.Name] = $prop.Value }
    }
    $abis = New-Object System.Collections.ArrayList
    foreach ($abi in $versionMap.Keys) {
        $file = Join-Path $sourceDir "$id/$abi/$id-$abi.koreplugin"
        if (-not (Test-Path -LiteralPath $file)) {
            Write-Warning "缺少产物，跳过：$id/$abi"
            continue
        }
        $item = Get-Item -LiteralPath $file
        $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
        $relName = if ($FlatUrls) { "$id-$abi.koreplugin" } else { "$id/$abi/$id-$abi.koreplugin" }
        if ($FlatUrls -and -not $CatalogOnly) {
            $flatTarget = Join-Path $Output $relName
            if ($item.FullName -ne $flatTarget) { Copy-Item -LiteralPath $item.FullName -Destination $flatTarget -Force }
        }
        [void]$abis.Add([ordered]@{
            version     = [string]$versionMap[$abi]
            abi         = [string]$abi
            url         = Get-JoinBase $BaseUrl $relName
            size        = [long]$item.Length
            sha256      = $hash
            minSdk      = 26
            publishedAt = $item.LastWriteTime.ToString("yyyy-MM-dd")
        })
    }
    if ($abis.Count -eq 0) { continue }
    $title = if ($titles.Contains($id)) { $titles[$id] } else { $id }
    $desc = if ($descriptions.Contains($id)) { $descriptions[$id] } else { "" }
    [void]$entries.Add([ordered]@{
        id          = $id
        name        = $title
        kind        = "plugin"
        description = $desc
        icon        = if ([string]::IsNullOrWhiteSpace($IconBase)) { "" } else { Get-JoinBase $IconBase "$id.png" }
        versions    = @($abis)
    })
    foreach ($v in $abis) { [void]$summary.Add("$id $($v.version) $($v.abi) $($v.size)B") }
}

if ($entries.Count -eq 0) { throw "没有找到任何插件包，请先构建：gradlew :app-mobile:assembleUniversalRelease" }

# 本体条目：市场里只允许一个 host，版本号用通道版本（hostVersion），版本码取 APK 实际值
if (Test-Path -LiteralPath $apkPath) {
    $apkItem = Get-Item -LiteralPath $apkPath
    $apkHash = (Get-FileHash -LiteralPath $apkPath -Algorithm SHA256).Hash.ToLowerInvariant()
    [void]$entries.Insert(0, [ordered]@{
        id          = "host"
        name        = "Free 本体"
        kind        = "host"
        description = "播放器本体（含守卫与插件框架）"
        icon        = if ([string]::IsNullOrWhiteSpace($IconBase)) { "" } else { Get-JoinBase $IconBase "host.png" }
        versions    = @([ordered]@{
            version     = [string]$versions.hostVersion
            # 本体是 universal APK，标记为 universal 才能被 32 位与 64 位设备同时匹配
            abi         = "universal"
            url         = Get-JoinBase $BaseUrl $apkItem.Name
            size        = [long]$apkItem.Length
            sha256      = $apkHash
            minSdk      = 26
            publishedAt = $apkItem.LastWriteTime.ToString("yyyy-MM-dd")
            notes       = "覆盖安装需与已安装本体同签名"
        })
    })
    [void]$summary.Add("host $($versions.hostVersion) apk $($apkItem.Length)B")
    # 相对地址时把 APK 一并放进站点根，保证 catalog.json 自洽
    if ([string]::IsNullOrWhiteSpace($BaseUrl) -and -not $CatalogOnly) {
        $apkTarget = Join-Path $Output $apkItem.Name
        if ($apkItem.FullName -ne $apkTarget) { Copy-Item -LiteralPath $apkItem.FullName -Destination $apkTarget -Force }
    }
} else {
    Write-Warning "没有找到本体 APK（$apkPath），目录里只有插件条目"
}

$mirrorList = New-Object System.Collections.ArrayList
foreach ($item in $Mirrors) {
    $sep = $item.IndexOf("=")
    if ($sep -lt 1) { throw "加速线路格式应为 名称=前缀：$item" }
    $mirrorName = $item.Substring(0, $sep).Trim()
    $mirrorPrefix = $item.Substring($sep + 1).Trim()
    if (-not $mirrorPrefix.StartsWith("http")) { throw "加速前缀必须是 http(s) 地址：$item" }
    [void]$mirrorList.Add([ordered]@{ name = $mirrorName; prefix = $mirrorPrefix })
}

$catalog = [ordered]@{
    schemaVersion = 1
    name          = $MarketName
    description   = $MarketDescription
    updatedAt     = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ssK")
    mirrors       = @($mirrorList)
    entries       = @($entries)
}

if (-not (Test-Path -LiteralPath $Output)) { New-Item -ItemType Directory -Force -Path $Output | Out-Null }
$target = Join-Path $Output "catalog.json"
$json = $catalog | ConvertTo-Json -Depth 8
Set-Content -LiteralPath $target -Value $json -Encoding UTF8

Write-Host "已生成市场目录：$target"
$summary | ForEach-Object { Write-Host "  $_" }
Write-Host "总计 $($entries.Count) 个条目。把这个目录（catalog.json + 各包）整体托管即可在市场里填 $(Get-JoinBase $BaseUrl 'catalog.json')"
