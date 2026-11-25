# One host APK; each external plugin has its own directory and ABI package.
param(
    [string]$JavaHome = "",
    [string]$PythonExe = "",
    [string]$VerifierPython = "python",
    [switch]$LocalBaseline,
    [switch]$NoBuild
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Split-Path -Parent $PSScriptRoot)).Path
if (-not (Test-Path -LiteralPath (Join-Path $root "keystore.properties"))) {
    throw "Official release signing configuration is required."
}
if (-not $JavaHome) {
    $jdkCandidates = @(
        $env:JAVA_HOME,
        (Get-ChildItem -Path (Join-Path $env:USERPROFILE ".jdks") -Directory -ErrorAction SilentlyContinue |
            Where-Object Name -Match '(^|[-_])21\.0\.13([+._-]|$)' | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName),
        (Get-ChildItem -Path "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue |
            Where-Object Name -Match '^jdk-21\.0\.13' | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
    )
    foreach ($candidate in $jdkCandidates) {
        if ($candidate -and (Test-Path -LiteralPath (Join-Path $candidate "bin\java.exe"))) {
            $JavaHome = $candidate
            break
        }
    }
}
if (-not $JavaHome) { throw "Temurin JDK 21.0.13+9 is required. Install it or specify -JavaHome." }
$javaVersion = (& (Join-Path $JavaHome "bin\java.exe") -version 2>&1 | Select-Object -First 1).ToString()
if ($javaVersion -notmatch 'version "21\.0\.13(?:\+|"|\s)') {
    throw "Release builds require Temurin-compatible Java 21.0.13 to match GitHub Actions. Found: $javaVersion"
}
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
    # Windows 的 zipfile 不接受 1980 年之前的时间戳，pip 生成启动脚本时会踩到
    SOURCE_DATE_EPOCH = if ($IsWindows) { "315532800" } else { "0" }
    PYTHONHASHSEED = "0"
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

    if (-not $LocalBaseline) {
        $gh = Get-Command gh -ErrorAction SilentlyContinue
        if (-not $gh) { throw "GitHub CLI is required to sync the official release baseline. Use -LocalBaseline only for offline diagnostics." }
        $latestTag = (& gh release list --repo ingriddaleusag-dotcom/Koreplay --limit 1 --json tagName --jq '.[0].tagName // empty').Trim()
        if ($LASTEXITCODE -ne 0) { throw "Cannot read the latest official release. Use -LocalBaseline only for offline diagnostics." }
        if ($latestTag) {
            Write-Host "Restoring component baseline from official release $latestTag"
            $hasState = (& gh release view $latestTag --repo ingriddaleusag-dotcom/Koreplay --json assets --jq 'any(.assets[]; .name == "mobile-release-state.json")').Trim()
            if ($LASTEXITCODE -ne 0) { throw "Cannot inspect release assets for $latestTag." }
            if ($hasState -eq "true") {
                $remoteState = Join-Path $root "build\mobile-release-state-remote"
                New-Item -ItemType Directory -Path $remoteState -Force | Out-Null
                & gh release download $latestTag --repo ingriddaleusag-dotcom/Koreplay --pattern mobile-release-state.json --dir $remoteState --clobber
                if ($LASTEXITCODE -ne 0) { throw "Cannot download the official release baseline for $latestTag." }
                & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") restore-state --root $root --dist $dist --state-file (Join-Path $remoteState "mobile-release-state.json")
                if ($LASTEXITCODE -ne 0) { throw "Cannot restore the official release baseline." }
                $restored = Get-Content -LiteralPath (Join-Path $dist "baseline\state.json") -Raw | ConvertFrom-Json
                if ($restored.fingerprintScheme -ne "content-v1") {
                    # Older baselines compared raw DEX files; recompute them from the published plugins.
                    $published = Join-Path $root "build\mobile-release-published"
                    if (Test-Path -LiteralPath $published) { Remove-Item -LiteralPath $published -Recurse -Force }
                    New-Item -ItemType Directory -Path $published -Force | Out-Null
                    & gh release download $latestTag --repo ingriddaleusag-dotcom/Koreplay --pattern '*.koreplugin' --dir $published
                    if ($LASTEXITCODE -ne 0) { throw "Cannot download published plugins for $latestTag." }
                    $digests = Join-Path $root "build\mobile-release-published-digests.json"
                    & (Join-Path $root "gradlew.bat") ':app-mobile:pluginContentDigests' '--console=plain' "-PpluginDir=$published" "-PdigestOutput=$digests"
                    if ($LASTEXITCODE -ne 0) { throw "Cannot compute published plugin digests." }
                    & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") migrate-fingerprints --root $root --dist $dist --digests $digests --published $published
                    if ($LASTEXITCODE -ne 0) { throw "Cannot migrate the release baseline." }
                }
                $restored = Get-Content -LiteralPath (Join-Path $dist "baseline\state.json") -Raw | ConvertFrom-Json
                if ($restored.hostFingerprintScheme -ne "host-content-v1") {
                    $hostDir = Join-Path $root "build\mobile-release-published-host"
                    New-Item -ItemType Directory -Path $hostDir -Force | Out-Null
                    $hostTag = ""
                    $hostAsset = ""
                    $releaseTags = & gh release list --repo ingriddaleusag-dotcom/Koreplay --limit 100 --json tagName --jq '.[].tagName'
                    if ($LASTEXITCODE -ne 0) { throw "Cannot inspect published APKs for the host fingerprint migration." }
                    foreach ($candidateTag in $releaseTags) {
                        $candidateAsset = (& gh release view $candidateTag --repo ingriddaleusag-dotcom/Koreplay --json assets --jq '.assets[] | select(.name | endswith(".apk")) | .name' | Select-Object -First 1)
                        if ($LASTEXITCODE -ne 0) { throw "Cannot inspect release assets for $candidateTag." }
                        if ($candidateAsset) { $hostTag = $candidateTag; $hostAsset = $candidateAsset.Trim(); break }
                    }
                    if (-not $hostAsset) { throw "No published host APK is available for the host fingerprint migration." }
                    & gh release download $hostTag --repo ingriddaleusag-dotcom/Koreplay --pattern $hostAsset --dir $hostDir --clobber
                    if ($LASTEXITCODE -ne 0) { throw "Cannot download the released host APK for $hostTag." }
                    & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") migrate-host-fingerprint --root $root --dist $dist --apk (Join-Path $hostDir $hostAsset)
                    if ($LASTEXITCODE -ne 0) { throw "Cannot migrate the host fingerprint baseline." }
                }
            } else {
                Write-Host "Latest release has no component state; initializing fresh component versions."
                & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") initialize-state --root $root --dist $dist
            }
            if ($LASTEXITCODE -ne 0) { throw "Cannot restore the official release baseline." }
        } else {
            Write-Host "No official release found; initializing fresh 1.0.0 component versions."
            & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") initialize-state --root $root --dist $dist
            if ($LASTEXITCODE -ne 0) { throw "Cannot restore the initial release baseline." }
        }
    }
    if (-not $NoBuild) {
        & (Get-Command pwsh -ErrorAction Stop).Source -NoProfile -File (Join-Path $PSScriptRoot "gen-changelog.ps1")
        if ($LASTEXITCODE -ne 0) { throw "Changelog generation failed: $LASTEXITCODE" }
    }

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
    if ($plan.requiresRebuild -and -not $NoBuild) {
        Invoke-MobileReleaseBuild $plannedVersions
        # 版本号写进了清单，重建后指纹会变，按新产物重新规划一次
        & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") plan --root $root --dist $dist --stage $stage
        if ($LASTEXITCODE -ne 0) { throw "Release comparison failed: $LASTEXITCODE" }
    } elseif ($NoBuild -and $plan.requiresRebuild) { throw "-NoBuild cannot publish a release whose component versions need incrementing." }

    & $VerifierPython (Join-Path $PSScriptRoot "ci\mobile-release.py") publish --root $root --dist $dist --stage $stage
    if ($LASTEXITCODE -ne 0) { throw "Release publishing failed: $LASTEXITCODE" }
} finally {
    Pop-Location
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], "Process")
    }
}
