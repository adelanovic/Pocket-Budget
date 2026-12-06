param([switch]$SkipBuild)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$toolsRoot = Join-Path $env:LOCALAPPDATA 'PocketBudgetTools'
if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath "$toolsRoot\java")) {
    $env:JAVA_HOME = (Get-ChildItem "$toolsRoot\java" -Directory | Select-Object -First 1).FullName
}
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = "$toolsRoot\sdk" }
$env:ANDROID_AVD_HOME = Join-Path $toolsRoot 'avd'
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$avdManager = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin\avdmanager.bat'
$deviceName = 'Pocket_Budget_Test'
$serial = 'emulator-5580'
$apk = Join-Path $projectRoot 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path -LiteralPath $emulator) -or -not (Test-Path -LiteralPath "$env:ANDROID_HOME\system-images\android-35\default\x86_64\package.xml")) {
    throw 'Install the Android emulator and system-images;android-35;default;x86_64 with SDK Manager first. See README.md.'
}
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to your JDK 17 directory.' }
New-Item -ItemType Directory -Force -Path $env:ANDROID_AVD_HOME | Out-Null
if (-not (Test-Path -LiteralPath "$env:ANDROID_AVD_HOME\$deviceName.ini")) {
    if (-not (Test-Path -LiteralPath $avdManager)) { throw 'Android avdmanager is missing. See README.md.' }
    Write-Host 'Creating your local Android test phone...'
    'no' | & $avdManager create avd --name $deviceName --package 'system-images;android-35;default;x86_64' --device 'pixel_6'
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the Android virtual device.' }
}
Push-Location $projectRoot
try {
    if (-not $SkipBuild) {
        Write-Host 'Building the current app...'
        & .\gradlew.bat assembleDebug --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'App build failed.' }
    }
    if (-not (Test-Path -LiteralPath $apk)) { throw 'No debug APK found. Run again without -SkipBuild.' }
    & $adb start-server
    $devices = (& $adb devices) -join "`n"
    if ($devices -match "(?m)^$serial\s") {
        $runningName = (& $adb -s $serial emu avd name 2>$null | Select-Object -First 1)
        if ($runningName -ne $deviceName) { throw "Port 5580 is occupied by another emulator. Close it and retry." }
    } else {
        & $emulator -accel-check
        if ($LASTEXITCODE -ne 0) { throw 'Android hardware acceleration is unavailable. Enable Windows Hypervisor Platform and restart Windows, then retry.' }
        Write-Host 'Starting Android. The first boot can take a few minutes...'
        # This is the interactive emulator window requested for manual app testing.
        Start-Process -FilePath $emulator -ArgumentList @('-avd', $deviceName, '-port', '5580', '-gpu', 'swiftshader', '-memory', '2048', '-no-snapshot-load') | Out-Null
    }
    $deadline = (Get-Date).AddMinutes(5)
    $booted = $false
    do {
        Start-Sleep -Seconds 2
        # ADB can report 'offline' during normal startup; keep waiting in that case.
        $ErrorActionPreference = 'Continue'
        $bootValue = & $adb -s $serial shell getprop sys.boot_completed 2>$null
        $ErrorActionPreference = 'Stop'
        $booted = (($bootValue -join '').Trim() -eq '1')
    } while (-not $booted -and (Get-Date) -lt $deadline)
    if (-not $booted) { throw 'Android did not finish booting in five minutes. Leave the emulator open and try the launcher again.' }
    & $adb -s $serial install -r $apk
    if ($LASTEXITCODE -ne 0) { throw 'App installation failed. Existing app data has not been removed.' }
    & $adb -s $serial shell mkdir -p /sdcard/Download/PocketBudgetSamples
    foreach ($sample in Get-ChildItem (Join-Path $projectRoot 'samples') -Filter '*.csv') {
        & $adb -s $serial push $sample.FullName "/sdcard/Download/PocketBudgetSamples/$($sample.Name)"
        if ($LASTEXITCODE -ne 0) { throw "Could not copy sample $($sample.Name)." }
    }
    & $adb -s $serial shell input keyevent 82
    & $adb -s $serial shell am start -W -n com.pocketbudget.local/.MainActivity
    if ($LASTEXITCODE -ne 0) { throw 'The app could not be opened.' }
    Write-Host 'Pocket Budget is ready in the Android emulator.'
    Write-Host 'Sample CSVs: Files > Choose CSV > Downloads > PocketBudgetSamples.'
    Write-Host 'Your test data stays in this virtual phone between launches. Close its window when done.'
} finally { Pop-Location }
