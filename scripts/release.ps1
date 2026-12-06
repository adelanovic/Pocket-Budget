# Builds the signed release APK, copies it to dist/, and publishes it as a GitHub release
# named after versionName in app/build.gradle. Needs the GitHub CLI signed in (gh auth login).
# Optional: -Notes path\to\notes.md for the release description.
param([string]$Notes = '')
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$gh = (Get-Command gh -ErrorAction SilentlyContinue).Source
if (-not $gh) { $gh = 'C:\Program Files\GitHub CLI\gh.exe' }

$version = (Select-String -Path "$root\app\build.gradle" -Pattern "versionName '([^']+)'").Matches[0].Groups[1].Value
$tag = "v$version"
# "release not found" is the expected answer here, so don't treat gh's message as an error.
$ErrorActionPreference = 'Continue'
& $gh release view $tag --repo adelanovic/thank-me-later 2>&1 | Out-Null
$exists = $LASTEXITCODE -eq 0
$ErrorActionPreference = 'Stop'
if ($exists) { throw "Release $tag already exists. Raise versionCode and versionName first." }

# Gradle prints harmless notes on stderr; judge the build by whether it threw instead.
$ErrorActionPreference = 'Continue'
try { & "$PSScriptRoot\build.ps1" -Release; $built = $true } catch { $built = $false }
$ErrorActionPreference = 'Stop'
if (-not $built) { throw 'Build or tests failed; nothing was published.' }
$apk = "$root\dist\thank-me-later-$version.apk"
New-Item -ItemType Directory -Force "$root\dist" | Out-Null
Copy-Item "$root\app\build\outputs\apk\release\app-release.apk" $apk -Force
$hash = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower()

$ghArgs = @('release', 'create', $tag, $apk, '--repo', 'adelanovic/thank-me-later', '--target', 'main',
  '--title', "Thank Me Later $version", '--latest')
if ($Notes) { $ghArgs += @('--notes-file', $Notes) }
else {
  $ghArgs += @('--notes', "Install: download the APK below on your phone and open it. It installs over an earlier Thank Me Later and keeps your data.`n`nSHA-256: ``$hash``")
}
& $gh @ghArgs
if ($LASTEXITCODE -ne 0) { throw 'Publishing the release failed.' }
Write-Host "Published $tag with $apk"
