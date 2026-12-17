# Start the existing Pixel_10 AVD with separate press and release events for held keys.
[CmdletBinding()]
param([switch]$CheckOnly)

$ErrorActionPreference='Stop'
$project=$PSScriptRoot
$local=Join-Path $project 'local.properties'
$property=if (Test-Path -LiteralPath $local) {
    $line=Get-Content -LiteralPath $local | Where-Object {$_ -match '^\s*sdk\.dir\s*='} | Select-Object -First 1
    if ($line) { ($line -replace '^\s*sdk\.dir\s*=\s*','').Replace('\:',':').Replace('\\','\') }
}
$sdk=@($property,$env:ANDROID_SDK_ROOT,$env:ANDROID_HOME,(Join-Path $env:LOCALAPPDATA 'Android\Sdk')) |
    Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'platform-tools\adb.exe')) -and
        (Test-Path -LiteralPath (Join-Path $_ 'emulator\emulator.exe')) } | Select-Object -First 1
if (!$sdk) { throw 'Set sdk.dir in local.properties or set ANDROID_SDK_ROOT to an SDK with the Android emulator.' }
$adb=Join-Path $sdk 'platform-tools\adb.exe'
$emulator=Join-Path $sdk 'emulator\emulator.exe'
function Find-DrivePixel {
    foreach ($row in (& $adb devices)) {
        if ($row -match '^(emulator-[0-9]+)\s+device\b') {
            $serial=$Matches[1]
            $name=& $adb -s $serial emu avd name | Select-Object -First 1
            if ($name -and $name.Trim() -eq 'Pixel_10') { return $serial }
        }
    }
}
function Get-DrivePixelProcess {
    Get-CimInstance Win32_Process -Filter "name like 'qemu-system%'" | Where-Object {
        $_.CommandLine -match '(?i)(?:-avd\s+"?|@)Pixel_10"?(?:\s|$)'
    }
}
$target=Find-DrivePixel
$running=Get-DrivePixelProcess
if ($running -and ($running.CommandLine -match '-qt-hide-window' -or
                   $running.CommandLine -notmatch '\bQtRawKeyboardInput\b')) {
    Write-Warning 'Held WASD combinations require the standalone emulator with raw keyboard input. Close Pixel_10 and run Start-DrivePixel.ps1 again.'
}
if ($CheckOnly -and !$target) { throw 'Pixel_10 is not currently connected.' }
if (!$target -and !$running) {
    if ('Pixel_10' -notin (& $emulator -list-avds)) { throw 'Pixel_10 AVD was not found.' }
    Start-Process -FilePath $emulator -WindowStyle Hidden -ArgumentList @(
        '-avd','Pixel_10','-no-snapshot','-gpu','host','-no-boot-anim','-feature','QtRawKeyboardInput'
    )
}
$until=(Get-Date).AddMinutes(3)
while (!$target -or (& $adb -s $target shell getprop sys.boot_completed) -ne '1') {
    if ((Get-Date) -gt $until) { throw 'Pixel_10 did not finish starting.' }
    Start-Sleep -Seconds 2
    $target=Find-DrivePixel
}
[pscustomobject]@{ Adb=$adb; Serial=$target }
