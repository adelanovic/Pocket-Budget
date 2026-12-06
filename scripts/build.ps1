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
        & .\gradlew.bat testDebugUnitTest lintRelease assembleRelease --console=plain
    } else { & .\gradlew.bat testDebugUnitTest lintDebug assembleDebug --console=plain }
    if ($LASTEXITCODE -ne 0) { throw 'Build or tests failed.' }
} finally { Pop-Location }
