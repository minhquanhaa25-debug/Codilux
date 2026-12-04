# scripts/verify_device.ps1
# Device & ADB Verification Script for BookReader
[CmdletBinding()]
param(
    [string]$DeviceSerial = "10CF910QKA001GL",
    [string]$AdbPath = "C:\Users\Dell\android-sdk\platform-tools\adb.exe",
    [string]$PackageName = "com.example.bookreader"
)

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "    BookReader Target Device & ADB Verification Suite     " -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

# 1. Verify ADB executable
if (-not (Test-Path $AdbPath)) {
    Write-Error "ADB binary not found at '$AdbPath'. Aborting."
    exit 1
}

function Exec-Adb([string]$AdbCommand) {
    $cmd = "`"$AdbPath`" $AdbCommand"
    $lines = cmd.exe /c $cmd 2>&1
    return ($lines | Where-Object { $_ -notmatch '^\* daemon|^adb server version' })
}

# Ensure daemon is running and get version
$null = Exec-Adb "start-server"
Start-Sleep -Milliseconds 500
$versionOut = Exec-Adb "version"
$adbVersion = ($versionOut | Select-Object -First 1)
Write-Host "[1/6] ADB Binary: $adbVersion" -ForegroundColor Green

# 2. Check Device Connection
$devicesOut = (Exec-Adb "devices" | Out-String)
if ($devicesOut -notmatch $DeviceSerial) {
    Start-Sleep -Seconds 2
    $devicesOut = (Exec-Adb "devices" | Out-String)
}

if ($devicesOut -match $DeviceSerial) {
    Write-Host "[2/6] Device Presence: Connected ($DeviceSerial)" -ForegroundColor Green
} else {
    Write-Error "Target device '$DeviceSerial' is not connected or unauthorized.`n$devicesOut"
    exit 1
}

# 3. Query Device Hardware & OS Properties
$model = ((Exec-Adb "-s $DeviceSerial shell getprop ro.product.model") -join "").Trim()
$manufacturer = ((Exec-Adb "-s $DeviceSerial shell getprop ro.product.manufacturer") -join "").Trim()
$osRelease = ((Exec-Adb "-s $DeviceSerial shell getprop ro.build.version.release") -join "").Trim()
$sdkVersion = ((Exec-Adb "-s $DeviceSerial shell getprop ro.build.version.sdk") -join "").Trim()
$abi = ((Exec-Adb "-s $DeviceSerial shell getprop ro.product.cpu.abi") -join "").Trim()

Write-Host "[3/6] Device Properties:" -ForegroundColor Green
Write-Host "      - Manufacturer: $manufacturer"
Write-Host "      - Model:        $model"
Write-Host "      - OS Release:   Android $osRelease (SDK $sdkVersion)"
Write-Host "      - CPU ABI:      $abi"

# 4. Verify Package Presence & Launch MainActivity
$pkgCheck = (Exec-Adb "-s $DeviceSerial shell pm list packages $PackageName" | Out-String)
if ($pkgCheck -notmatch $PackageName) {
    Write-Warning "Package $PackageName is not yet installed on device."
} else {
    Write-Host "[4/6] Launching $PackageName/.MainActivity..." -ForegroundColor Green
    $null = Exec-Adb "-s $DeviceSerial shell am start -n $PackageName/.MainActivity"
    Start-Sleep -Seconds 2

    $pidVal = ((Exec-Adb "-s $DeviceSerial shell pidof $PackageName") -join "").Trim()
    if ($pidVal -match '^\d+') {
        Write-Host "      - Process running with PID: $pidVal" -ForegroundColor Green
    } else {
        Write-Warning "      - App process PID not found after launch."
    }
}

# 5. Sandbox Inspection via run-as (Book Headers)
Write-Host "[5/6] Inspecting Sandbox Files (files/Books)..." -ForegroundColor Green
$sandboxBooks = Exec-Adb "-s $DeviceSerial shell run-as $PackageName ls -l files/Books"
if ($sandboxBooks -and ($sandboxBooks | Out-String) -notmatch "not found|denied") {
    Write-Host "      - Sandbox files list:"
    $sandboxBooks | ForEach-Object { Write-Host "        $_" -ForegroundColor DarkGray }

    # Verify EPUB magic header
    $headerHex = ((Exec-Adb "-s $DeviceSerial shell `"run-as $PackageName sh -c 'head -c 4 files/Books/Alice_en.epub | xxd -p'`"") -join "").Trim()
    if ($headerHex -eq "504b0304") {
        Write-Host "      - Alice_en.epub magic header: 504B0304 (PK\x03\x04 EPUB Zip Valid)" -ForegroundColor Green
    } else {
        Write-Host "      - Alice_en.epub header returned: $headerHex" -ForegroundColor Yellow
    }
} else {
    Write-Host "      - (No internal book files found or run-as permission denied)" -ForegroundColor Yellow
}

# 6. SQLite Database Verification
Write-Host "[6/6] Inspecting SQLite Database (databases/books.db)..." -ForegroundColor Green
$dbRecords = Exec-Adb "-s $DeviceSerial shell run-as $PackageName sqlite3 databases/books.db \`"SELECT title, format, filePath FROM books;\`""
if ($dbRecords -and ($dbRecords | Out-String) -notmatch "unable to open|no such|error") {
    Write-Host "      - Stored books:"
    $dbRecords | ForEach-Object { Write-Host "        * $_" -ForegroundColor Cyan }
} else {
    Write-Host "      - (Database not initialized or empty)" -ForegroundColor Yellow
}

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "   Device & Sandbox Verification Finished Successfully    " -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
exit 0
