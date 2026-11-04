# One host APK; each external plugin has its own directory and ABI package.
param(
    [string]$JavaHome = "",
    [string]$PythonExe = "",
    [string]$VerifierPython = "python",
    [switch]$NoBuild
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Split-Path -Parent $PSScriptRoot)).Path
if (-not (Test-Path -LiteralPath (Join-Path $root "keystore.properties"))) {
    throw "Official release signing configuration is required."
}
if (-not $JavaHome) {
    foreach ($candidate in @($env:JAVA_HOME, (Join-Path $env:USERPROFILE ".jdks\jbr-17.0.14"))) {
        if ($candidate -and (Test-Path -LiteralPath (Join-Path $candidate "bin\java.exe"))) {
            $JavaHome = $candidate
            break
        }
    }
}
if (-not $JavaHome) { throw "Specify a JDK with -JavaHome." }
if (-not $PythonExe) {
    $candidate = Join-Path $env:LOCALAPPDATA "Programs\Python\Python310\python.exe"
    if (Test-Path -LiteralPath $candidate) { $PythonExe = $candidate }
}
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$buildTools = Get-ChildItem -LiteralPath (Join-Path $sdk "build-tools") -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (-not $buildTools) { throw "Android SDK build tools are required." }

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$dist = Join-Path $root "dist"
$stage = Join-Path $root "build\mobile-release-stage-$timestamp"
$versionFile = Join-Path $dist "versions.json"
if (-not (Test-Path -LiteralPath $versionFile)) { $versionFile = Join-Path $root "tools\plugin-api\versions.json" }
$environment = @{
    JAVA_HOME = $JavaHome
    ANDROID_HOME = $sdk
    ANDROID_BUILD_TOOLS = $buildTools.Name
    RELEASE_FLAVOR = "universal"
    RELEASE_TAG = "stage-$timestamp"
    RELEASE_OUTPUT_DIR = $stage
    GITHUB_STEP_SUMMARY = (Join-Path $root "build\mobile-package-summary.md")
}
$previous = @{}
foreach ($key in $environment.Keys) {
    $previous[$key] = [Environment]::GetEnvironmentVariable($key, "Process")
    [Environment]::SetEnvironmentVariable($key, $environment[$key], "Process")
}
Push-Location $root
try {
    New-Item -ItemType Directory -Path (Join-Path $root "build") -Force | Out-Null
    function Clear-MobileStage {
        if (-not (Test-Path -LiteralPath $stage)) { return }
        $buildRoot = (Resolve-Path (Join-Path $root "build")).Path.TrimEnd('\') + '\'
        $resolvedStage = (Resolve-Path -LiteralPath $stage).Path
        if (-not $resolvedStage.StartsWith($buildRoot, [StringComparison]::OrdinalIgnoreCase) -or
            $resolvedStage -ne [System.IO.Path]::GetFullPath($stage)) {
            throw "Refusing to clear a stage outside this build directory: $resolvedStage"
        }
        Remove-Item -LiteralPath $resolvedStage -Recurse -Force
    }
    & $VerifierPython (Join-Path $PSScriptRoot "ci\update-plugin-resource-ids.py")
    if ($LASTEXITCODE -ne 0) { throw "Plugin resource compatibility check failed: $LASTEXITCODE" }
    $previous["GITHUB_SHA"] = $env:GITHUB_SHA
    $env:GITHUB_SHA = (& git rev-parse HEAD).Trim()
    if ($LASTEXITCODE -ne 0) { throw "Cannot read source revision." }

    function Invoke-MobileReleaseBuild([string]$versionsPath) {
        Clear-MobileStage
        New-Item -ItemType Directory -Path $stage -Force | Out-Null
        $env:RELEASE_OUTPUT_DIR = $stage
        $gradleArgs = @(':app-mobile:assembleUniversalRelease', '--console=plain', "-PmobileReleaseVersionFile=$versionsPath")
        if ($PythonExe) { $gradleArgs += "-PpythonExe=$PythonExe" }
        $wheelDir = Join-Path $root "build\pywheels"
        if (Test-Path -LiteralPath $wheelDir) { $gradleArgs += "-PpyWheelDir=$wheelDir" }
        & (Join-Path $root "gradlew.bat") @gradleArgs
        if ($LASTEXITCODE -ne 0) { throw "Build failed: $LASTEXITCODE" }
        & $VerifierPython (Join-Path $PSScriptRoot "ci\package-apk.py")
        if ($LASTEXITCODE -ne 0) { throw "Package verification failed: $LASTEXITCODE" }
    }

    if (-not $NoBuild) { Invoke-MobileReleaseBuild $versionFile }
    else {
        Clear-MobileStage
        New-Item -ItemType Directory -Path $stage -Force | Out-Null
        $env:RELEASE_OUTPUT_DIR = $stage
        & $VerifierPython (Join-Path $PSScriptRoot "ci\package-apk.py")
        if ($LASTEXITCODE -ne 0) { throw "Package verification failed: $LASTEXITCODE" }
    }
    & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") plan --root $root --dist $dist --stage $stage
    if ($LASTEXITCODE -ne 0) { throw "Release comparison failed: $LASTEXITCODE" }
    $plan = Get-Content -LiteralPath (Join-Path $root "build\mobile-release-plan.json") -Raw | ConvertFrom-Json
    $plannedVersions = Join-Path $root "build\mobile-release-versions.json"
    if ($plan.requiresRebuild -and -not $NoBuild) { Invoke-MobileReleaseBuild $plannedVersions }
    elseif ($NoBuild -and $plan.requiresRebuild) { throw "-NoBuild cannot publish a release whose component versions need incrementing." }

    & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") publish --root $root --dist $dist --stage $stage
    if ($LASTEXITCODE -ne 0) { throw "Release publishing failed: $LASTEXITCODE" }
} finally {
    Pop-Location
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], "Process")
    }
}
