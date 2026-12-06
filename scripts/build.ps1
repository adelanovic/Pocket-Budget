param([switch]$Release)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$toolsRoot = Join-Path $env:LOCALAPPDATA 'PocketBudgetTools'
if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath "$toolsRoot\java")) {
    $env:JAVA_HOME = (Get-ChildItem "$toolsRoot\java" -Directory | Select-Object -First 1).FullName
}
if (-not $env:ANDROID_HOME -and (Test-Path -LiteralPath "$toolsRoot\sdk")) { $env:ANDROID_HOME = "$toolsRoot\sdk" }
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to a JDK 17 installation.' }
if (-not $env:ANDROID_HOME -and -not (Test-Path -LiteralPath "$projectRoot\local.properties")) { throw 'Set ANDROID_HOME or configure sdk.dir in local.properties.' }
Push-Location $projectRoot
try {
    if ($Release) {
        $signingPath = if ($env:POCKET_BUDGET_SIGNING_PROPERTIES) { $env:POCKET_BUDGET_SIGNING_PROPERTIES } else { Join-Path $env:USERPROFILE '.pocket-budget\signing.properties' }
        if (-not (Test-Path -LiteralPath $signingPath)) { throw 'Configure a personal release signing key first. See README.md.' }
    }
    # Gradle writes harmless notes to stderr. Windows PowerShell treats those as errors when output
    # is captured, so judge the build by Gradle's exit code alone.
    $ErrorActionPreference = 'Continue'
    if ($Release) { & .\gradlew.bat testDebugUnitTest lintRelease assembleRelease --console=plain 2>&1 | ForEach-Object { "$_" } }
    else { & .\gradlew.bat testDebugUnitTest lintDebug assembleDebug --console=plain 2>&1 | ForEach-Object { "$_" } }
    $exit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($exit -ne 0) { throw 'Build or tests failed.' }
} finally { Pop-Location }
