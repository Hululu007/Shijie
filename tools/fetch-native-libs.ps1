<#
.SYNOPSIS
  本机取原生库：从 GitHub Release 下载 native-libs 归档并解压回工作区。

.DESCRIPTION
  原生库（ffmpeg / ijk / p2p / node / player，29 个 .so，约 350 MiB）不在 git 索引里，
  新克隆的仓库直接编译会缺 .so。先跑这个脚本，再用 gradle 编译。

  它做的事和 CI 里 release.yml 的 Fetch native libraries 完全一样：
  下载 native-libs.tar.gz + manifest.json → 逐个 sha256 校验 → 解压到仓库根目录。
  少一个文件都会报错退出，宁可编译不了，也不要拿着半套原生库去出包。

.EXAMPLE
  pwsh -File tools/fetch-native-libs.ps1

.EXAMPLE
  pwsh -File tools/fetch-native-libs.ps1 -Tag native-libs-1 -Force
#>
[CmdletBinding()]
param(
    # 归档所在的 Release 标签，必须与 release.yml 的 NATIVE_LIBS_TAG 一致
    [string]$Tag = 'native-libs-1',
    # 仓库（owner/repo），默认主仓
    [string]$Repo = 'fandouniuniune-prog/Shijie',
    # 已解压过也强制重下
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$work = Join-Path $env:TEMP "native-libs-$Tag"
$archive = Join-Path $work 'native-libs.tar.gz'
$manifest = Join-Path $work 'manifest.json'

function Get-Python {
    foreach ($candidate in @($env:PYTHON, 'python', 'python3')) {
        if (-not $candidate) { continue }
        try {
            $null = & $candidate --version 2>$null
            return $candidate
        } catch { }
    }
    throw '找不到 python：native-libs.py 的校验/解压要用它（3.8+）。'
}

$python = Get-Python

if (-not $Force -and (Test-Path $archive) -and (Test-Path $manifest)) {
    Write-Host "已有归档缓存：$archive（要重下加 -Force）"
} else {
    if (Test-Path $work) { Remove-Item -Recurse -Force $work }
    New-Item -ItemType Directory -Path $work -Force | Out-Null
    $base = "https://github.com/$Repo/releases/download/$Tag"
    Write-Host "下载 $base/native-libs.tar.gz（约 135 MB）…"
    Invoke-WebRequest -Uri "$base/native-libs.tar.gz" -OutFile $archive -UseBasicParsing
    Invoke-WebRequest -Uri "$base/manifest.json" -OutFile $manifest -UseBasicParsing
}

Write-Host '校验归档 → 解压到工作区…'
& $python (Join-Path $root 'tools/ci/native-libs.py') verify --archive $work
if ($LASTEXITCODE -ne 0) { throw "归档校验失败（$Tag）：别继续编译" }
& $python (Join-Path $root 'tools/ci/native-libs.py') extract --archive $work --root $root
if ($LASTEXITCODE -ne 0) { throw "解压失败（$Tag）" }
& $python (Join-Path $root 'tools/ci/native-libs.py') paths | Measure-Object -Line |
    ForEach-Object { Write-Host "工作区现已有 $($_.Lines) 个受管原生库" }
