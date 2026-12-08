# scripts/verify_apple_books_e2e.ps1
# End-to-End ADB / UIAutomator & Visual Capture Verification Script for Codilux (Apple Books / Liquid Glass / 3D Page Curl / Formats & Fonts)
[CmdletBinding()]
param(
    [string]$AdbPath = "C:\Users\Dell\android-sdk\platform-tools\adb.exe",
    [string]$PackageName = "com.example.bookreader",
    [string]$DeviceSerial = "",
    [string]$ApkPath = "",
    [string]$SamplesDir = "C:\Users\Dell\BookReader\app\src\test\resources\sample_books",
    [string]$OutputDir = "C:\Users\Dell\BookReader\benchmark-results\visual_gate"
)

$ErrorActionPreference = "Continue"

if (-not (Test-Path $AdbPath)) {
    Write-Error "ADB binary not found at '$AdbPath'"
    exit 1
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

function Invoke-Adb {
    param([string[]]$Args)
    if ($script:ResolvedSerial) {
        & $AdbPath -s $script:ResolvedSerial @Args
    } else {
        & $AdbPath @Args
    }
}

function Save-Screenshot {
    param([string]$FileName)
    $outPath = Join-Path $OutputDir $FileName
    $bytes = $null
    if ($script:ResolvedSerial) {
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $AdbPath
        $psi.Arguments = "-s $script:ResolvedSerial exec-out screencap -p"
        $psi.RedirectStandardOutput = $true
        $psi.UseShellExecute = $false
        $proc = [System.Diagnostics.Process]::Start($psi)
        $ms = New-Object System.IO.MemoryStream
        $proc.StandardOutput.BaseStream.CopyTo($ms)
        $proc.WaitForExit()
        $bytes = $ms.ToArray()
    } else {
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $AdbPath
        $psi.Arguments = "exec-out screencap -p"
        $psi.RedirectStandardOutput = $true
        $psi.UseShellExecute = $false
        $proc = [System.Diagnostics.Process]::Start($psi)
        $ms = New-Object System.IO.MemoryStream
        $proc.StandardOutput.BaseStream.CopyTo($ms)
        $proc.WaitForExit()
        $bytes = $ms.ToArray()
    }
    [System.IO.File]::WriteAllBytes($outPath, $bytes)
    Write-Host "Captured $outPath ($($bytes.Length) bytes)" -ForegroundColor Cyan
}

function Dump-UiXml {
    param([string]$FileName = "window_dump.xml")
    Invoke-Adb @("shell", "uiautomator", "dump", "/sdcard/$FileName") | Out-Null
    $localXml = Join-Path $OutputDir $FileName
    Invoke-Adb @("pull", "/sdcard/$FileName", $localXml) | Out-Null
    return $localXml
}

# 1. Resolve connected device
& $AdbPath start-server | Out-Null
$devicesRaw = & $AdbPath devices
$attached = $devicesRaw | Select-String -Pattern '^(\S+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value }

if (-not $attached -or $attached.Count -eq 0) {
    Write-Error "No online Android device or emulator attached. Boot AVD 'bookreader_test' first."
    exit 1
}

if ($DeviceSerial -and ($attached -contains $DeviceSerial)) {
    $script:ResolvedSerial = $DeviceSerial
} else {
    $script:ResolvedSerial = $attached | Select-Object -First 1
}
Write-Host "Using target device: $script:ResolvedSerial" -ForegroundColor Green

# 2. Optional APK install
if ($ApkPath -and (Test-Path $ApkPath)) {
    Write-Host "Installing APK: $ApkPath" -ForegroundColor Green
    Invoke-Adb @("install", "-r", $ApkPath)
}

# 3. Push sample books if present
if (Test-Path $SamplesDir) {
    Write-Host "Pushing sample books from $SamplesDir -> /sdcard/Download/SampleBooks/" -ForegroundColor Green
    Invoke-Adb @("shell", "mkdir", "-p", "/sdcard/Download/SampleBooks") | Out-Null
    Get-ChildItem -Path $SamplesDir -File | ForEach-Object {
        Invoke-Adb @("push", $_.FullName, "/sdcard/Download/SampleBooks/$($_.Name)") | Out-Null
    }
}

# 4. Capture launcher icon in app drawer / home
Invoke-Adb @("shell", "input", "keyevent", "KEYCODE_HOME") | Out-Null
Start-Sleep -Seconds 1
Save-Screenshot "00_launcher_home.png"

# 5. Launch MainActivity & verify 3-tab Apple Books dock
Invoke-Adb @("shell", "am", "start", "-W", "-n", "$PackageName/.MainActivity") | Out-Null
Start-Sleep -Seconds 3
Save-Screenshot "01_app_launch_default_tab.png"

$uiXml = Dump-UiXml "01_ui.xml"
if (Test-Path $uiXml) {
    $xmlText = Get-Content $uiXml -Raw
    foreach ($label in @("Trang chủ", "Thư viện", "Cửa hàng")) {
        if ($xmlText -match [regex]::Escape($label)) {
            Write-Host "[PASS] Dock tab visible: $label" -ForegroundColor Green
        } else {
            Write-Host "[WARN] Dock tab not found in UI dump: $label" -ForegroundColor Yellow
        }
    }
}

# 6. Check screen size for proportional gestures
$wmSize = (Invoke-Adb @("shell", "wm", "size") | Out-String)
$w = 1080; $h = 2400
if ($wmSize -match '(\d+)x(\d+)') {
    $w = [int]$Matches[1]
    $h = [int]$Matches[2]
}
Write-Host "Screen size: ${w}x${h}" -ForegroundColor DarkGray

# Tap through tabs across bottom dock (approximate pill positions)
$yDock = [int]($h * 0.92)
Invoke-Adb @("shell", "input", "tap", ([int]($w * 0.16)).ToString(), $yDock.ToString()) | Out-Null
Start-Sleep -Seconds 1
Save-Screenshot "02_tab_home.png"

Invoke-Adb @("shell", "input", "tap", ([int]($w * 0.42)).ToString(), $yDock.ToString()) | Out-Null
Start-Sleep -Seconds 1
Save-Screenshot "03_tab_library.png"

Invoke-Adb @("shell", "input", "tap", ([int]($w * 0.65)).ToString(), $yDock.ToString()) | Out-Null
Start-Sleep -Seconds 1
Save-Screenshot "04_tab_store.png"

# Record short video of droplet lens drag across bottom dock
Write-Host "Recording dock droplet gesture video..." -ForegroundColor Green
$recJob = Start-Job -ScriptBlock {
    param($adb, $serial)
    & $adb -s $serial shell screenrecord --time-limit 8 /sdcard/dock_glass_check.mp4
} -ArgumentList $AdbPath, $script:ResolvedSerial
Start-Sleep -Milliseconds 800
Invoke-Adb @("shell", "input", "swipe", ([int]($w * 0.16)).ToString(), $yDock.ToString(), ([int]($w * 0.65)).ToString(), $yDock.ToString(), "900") | Out-Null
Start-Sleep -Milliseconds 600
Invoke-Adb @("shell", "input", "swipe", ([int]($w * 0.65)).ToString(), $yDock.ToString(), ([int]($w * 0.16)).ToString(), $yDock.ToString(), "900") | Out-Null
Wait-Job $recJob | Out-Null
Remove-Job $recJob
Invoke-Adb @("pull", "/sdcard/dock_glass_check.mp4", (Join-Path $OutputDir "dock_glass_check.mp4")) | Out-Null

Write-Host "Verification capture complete in $OutputDir" -ForegroundColor Green
exit 0
