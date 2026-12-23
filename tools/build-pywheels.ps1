# 构建 Chaquopy 需要、但 PyPI 只有源码包的本地 wheel（目前是 jsonpath）。
# 用途：pyramid 的 pip 解析在 Chaquopy 的 Android 目标下无法现编 jsonpath，
#       必须先在 build/pywheels 放一份纯 Python wheel，让 pip --find-links 找到它。
# 用法：powershell -File tools/build-pywheels.ps1
#       powershell -File tools/build-pywheels.ps1 -PythonExe "C:\Python310\python.exe"
param(
    [string]$PythonExe = "$env:LOCALAPPDATA\Programs\Python\Python310\python.exe",
    # 与 CI 保持一致的构建工具链，换了会让产物字节不同
    [string]$PipVersion = "26.2",
    [string]$SetuptoolsVersion = "84.1.0",
    [string]$Package = "jsonpath==0.82.2",
    [string]$IndexUrl = "https://pypi.tuna.tsinghua.edu.cn/simple"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$venv = Join-Path $root "build\pywheel-venv"
$wheelDir = Join-Path $root "build\pywheels"

if (-not (Test-Path $PythonExe)) { throw "找不到 Python 3.10：$PythonExe（用 -PythonExe 指定）" }

if (-not (Test-Path (Join-Path $venv "Scripts\python.exe"))) {
    Write-Host "创建 wheel 构建用 venv：$venv"
    & $PythonExe -m venv $venv
    if ($LASTEXITCODE -ne 0) { throw "venv 创建失败" }
}

$venvPy = Join-Path $venv "Scripts\python.exe"
Write-Host "安装固定工具链 pip==$PipVersion setuptools==$SetuptoolsVersion"
& $venvPy -m pip install --no-cache-dir -i $IndexUrl "pip==$PipVersion" "setuptools==$SetuptoolsVersion"
if ($LASTEXITCODE -ne 0) { throw "工具链安装失败" }

New-Item -ItemType Directory -Force -Path $wheelDir | Out-Null
Write-Host "构建 $Package 的 wheel 到 $wheelDir"
# 注意：pip 26 已移除 --out，必须用 -w/--wheel-dir
& $venvPy -m pip wheel --no-deps --no-build-isolation --no-cache-dir -w $wheelDir $Package -i $IndexUrl
if ($LASTEXITCODE -ne 0) { throw "wheel 构建失败" }

Get-ChildItem $wheelDir -Filter *.whl | ForEach-Object { Write-Host ("  {0}  {1} 字节" -f $_.Name, $_.Length) }
Write-Host "完成。接着可以运行 :pyramid:install<Flavor>PythonRequirements。"
