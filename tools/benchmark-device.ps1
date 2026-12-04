# Chạy benchmark 50 truy vấn trên điện thoại thật / emulator đang kết nối.
#
#   powershell -ExecutionPolicy Bypass -File tools/benchmark-device.ps1
#   powershell -ExecutionPolicy Bypass -File tools/benchmark-device.ps1 -Serial R58M123ABC
#   powershell -ExecutionPolicy Bypass -File tools/benchmark-device.ps1 -SkipBuild
#   powershell -ExecutionPolicy Bypass -File tools/benchmark-device.ps1 -Mirror
#
# Script tự build, cài app + test APK, chạy test instrumentation một lần cho cả
# 50 truy vấn, rồi kéo report JSON/Markdown về thư mục benchmark-results/.
#
# -Mirror: mở scrcpy để chiếu màn hình điện thoại lên máy tính.
# Tiến độ từng truy vấn hiện ngay trong cửa sổ này (đọc logcat BOOKBENCH) kèm
# thanh tiến độ, không phải đợi tới cuối.
#
# LƯU Ý: file này phải lưu dạng UTF-8 *có BOM*. Windows PowerShell 5.1 đọc file
# không BOM theo bảng mã ANSI, ký tự Việt sẽ bị hiểu nhầm thành dấu nháy cong và
# script báo lỗi "The string is missing the terminator".

param(
    [string]$Serial = "",
    [switch]$SkipBuild,
    [switch]$Mirror,
    [switch]$Diagnose
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

# Console dùng UTF-8 để tiếng Việt trong tên truy vấn không bị thành dấu hỏi.
try {
    & chcp.com 65001 > $null
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    $OutputEncoding = [System.Text.Encoding]::UTF8
} catch { }

$resultDir = Join-Path $root "benchmark-results"
New-Item -ItemType Directory -Force -Path $resultDir | Out-Null

# Ghi lại toàn bộ phiên chạy để xem lại khi cửa sổ đóng.
$transcriptPath = Join-Path $resultDir ("run-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log")
$transcriptOn = $false
try {
    Start-Transcript -Path $transcriptPath -Force | Out-Null
    $transcriptOn = $true
} catch { }

trap {
    Write-Host ""
    Write-Host "LỖI: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host $_.ScriptStackTrace -ForegroundColor DarkGray
    Write-Host "Log: $transcriptPath" -ForegroundColor DarkGray
    if ($transcriptOn) { try { Stop-Transcript | Out-Null } catch { } }
    exit 1
}

# JDK portable của phiên làm việc này (nếu có).
$portableJdk = "C:\Users\Dell\AppData\Local\Temp\opencode\jdk21\jdk-21.0.13+9"
if (Test-Path $portableJdk) {
    $env:JAVA_HOME = $portableJdk
    $env:Path = "$portableJdk\bin;$env:Path"
}

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { throw "Không tìm thấy adb trong PATH. Cài Android platform-tools rồi thử lại." }

# Chọn adb mới nhất trong các bản có sẵn: adb 1.0.32 trong PATH quá cũ, sẽ
# giết adb server 1.0.41 của scrcpy và làm rớt cửa sổ mirror.
function Resolve-AdbExe {
    $list = @()
    $onPath = (Get-Command adb -ErrorAction SilentlyContinue).Source
    if ($onPath) { $list += $onPath }
    foreach ($sdkVar in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)) {
        if ($sdkVar) {
            $p = Join-Path $sdkVar "platform-tools\adb.exe"
            if (Test-Path $p) { $list += $p }
        }
    }
    $winget = Get-ChildItem "$env:LOCALAPPDATA\Microsoft\WinGet\Packages" -Recurse -Filter adb.exe -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName
    if ($winget) { $list += $winget }

    $best = $null
    $bestVer = [version]"0.0"
    foreach ($exe in ($list | Select-Object -Unique)) {
        try {
            $raw = (& $exe version 2>$null | Select-Object -First 1)
            if ($raw -match "version\s+([\d.]+)") {
                $v = [version]$Matches[1]
                if ($v -gt $bestVer) { $bestVer = $v; $best = $exe }
            }
        } catch { }
    }
    if (-not $best) { throw "Không tìm thấy adb dùng được." }
    return [pscustomobject]@{ Path = $best; Version = $bestVer }
}

$adbInfo = Resolve-AdbExe
$adb = $adbInfo.Path
Write-Host "adb $($adbInfo.Version): $adb" -ForegroundColor DarkGray

function Invoke-Adb {
    param([string[]]$Arguments)
    if ($Serial) {
        & $adb -s $Serial @Arguments
    } else {
        & $adb @Arguments
    }
}

Write-Host "== Thiết bị đang kết nối ==" -ForegroundColor Cyan
$deviceLines = @((& $adb devices) | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" })
if ($deviceLines.Count -eq 0) {
    throw "Chưa có thiết bị nào ở trạng thái 'device'. Bật USB debugging rồi thử lại (adb devices)."
}
if (-not $Serial) {
    $Serial = ($deviceLines[0] -split "\s+")[0]
    Write-Host "Dùng thiết bị: $Serial"
} else {
    Write-Host "Dùng thiết bị chỉ định: $Serial"
}

if ($Diagnose) {
    Write-Host "Diagnose OK — adb + thiết bị đều ổn." -ForegroundColor Green
    Invoke-Adb @("devices")
    if ($transcriptOn) { try { Stop-Transcript | Out-Null } catch { } }
    return
}

if (-not $SkipBuild) {
    Write-Host "== Build app + test APK ==" -ForegroundColor Cyan
    Push-Location $root
    try {
        & "$root\gradlew.bat" ":app:assembleDebug" ":app:assembleDebugAndroidTest" --console=plain
        $buildExit = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($buildExit -ne 0) { exit $buildExit }
}

$appApk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
$testApk = Join-Path $root "app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk"
if (-not (Test-Path $appApk)) { throw "Không thấy $appApk. Bỏ -SkipBuild để build lại." }
if (-not (Test-Path $testApk)) { throw "Không thấy $testApk. Bỏ -SkipBuild để build lại." }

Write-Host "== Cài APK ==" -ForegroundColor Cyan
Invoke-Adb @("install", "-r", $appApk) | Out-Host
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Invoke-Adb @("install", "-r", $testApk) | Out-Host
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "== Chuẩn bị thiết bị (chống đóng băng nền) ==" -ForegroundColor Cyan
Invoke-Adb @("shell", "am", "force-stop", "com.example.bookreader") | Out-Null
Invoke-Adb @("shell", "svc", "power", "stayon", "true") | Out-Null
Invoke-Adb @("shell", "input", "keyevent", "KEYCODE_WAKEUP") | Out-Null
Invoke-Adb @("shell", "wm", "dismiss-keyguard") | Out-Null
Invoke-Adb @("shell", "settings", "put", "system", "screen_off_timeout", "1800000") | Out-Null
try { Invoke-Adb @("shell", "cmd", "deviceidle", "whitelist", "+com.example.bookreader") | Out-Null } catch { }

Write-Host ""
Write-Host "!! GIỮ ĐIỆN THOẠI Ở MÀN HÌNH NÀY — ĐỪNG MỞ APP KHÁC !!" -ForegroundColor Yellow
Write-Host "OriginOS/vivo đóng băng tiến trình khi bị đẩy xuống nền; lúc đó cả timeout" -ForegroundColor Yellow
Write-Host "của coroutine cũng đứng, benchmark sẽ treo giữa chừng." -ForegroundColor Yellow
Write-Host "Bắt đầu sau 5 giây..." -ForegroundColor Yellow
Start-Sleep -Seconds 5

# --- Mirror màn hình điện thoại lên máy tính (scrcpy) --------------------
if ($Mirror) {
    $scrcpy = (Get-Command scrcpy -ErrorAction SilentlyContinue).Source
    if (-not $scrcpy) {
        $scrcpy = Get-ChildItem "$env:LOCALAPPDATA\Microsoft\WinGet\Packages" -Recurse -Filter scrcpy.exe -ErrorAction SilentlyContinue |
            Select-Object -First 1 -ExpandProperty FullName
    }
    $existingMirror = Get-Process scrcpy -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
    if ($existingMirror) {
        Write-Host "Đã có cửa sổ mirror đang chạy (scrcpy PID $($existingMirror.Id)) — không mở thêm." -ForegroundColor Cyan
    } elseif ($scrcpy) {
        # scrcpy chết phần cửa sổ (handle = 0) vẫn chiếm device: dọn rồi mở lại.
        Get-Process scrcpy -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -eq 0 } |
            Stop-Process -Force -ErrorAction SilentlyContinue
        Write-Host "== Mở cửa sổ mirror (scrcpy) ==" -ForegroundColor Cyan
        Start-Process -FilePath $scrcpy -ArgumentList @(
            "-s", $Serial,
            "--stay-awake",
            "--max-size=1024",
            "--window-title=BookReader ($Serial)"
        ) | Out-Null
        Start-Sleep -Seconds 3
        $newMirror = Get-Process scrcpy -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
        if ($newMirror) {
            Write-Host "Mirror đang chạy (scrcpy PID $($newMirror.Id))." -ForegroundColor Cyan
        } else {
            Write-Warning "scrcpy chưa lên cửa sổ. Mở tay: scrcpy -s $Serial"
        }
    } else {
        Write-Warning "Không thấy scrcpy. Cài bằng: winget install Genymobile.scrcpy"
    }
}

# --- Chạy test + đọc logcat BOOKBENCH để in tiến độ realtime -------------
Write-Host "== Chạy benchmark 50 truy vấn (trong app, không gửi lệnh từng query) ==" -ForegroundColor Cyan
$instrLog = Join-Path $resultDir "instrument-output.txt"
$instrErr = Join-Path $resultDir "instrument-error.txt"

$logJob = Start-Job -ScriptBlock {
    param($adbPath, $serial)
    & $adbPath -s $serial logcat -s BOOKBENCH:I
} -ArgumentList $adb, $Serial

$instr = Start-Process -FilePath $adb -ArgumentList @(
    "-s", $Serial,
    "shell", "am", "instrument", "-w", "-r",
    "-e", "class", "com.example.bookreader.benchmark.SearchBenchmarkInstrumentedTest",
    "com.example.bookreader.test/androidx.test.runner.AndroidJUnitRunner"
) -RedirectStandardOutput $instrLog -RedirectStandardError $instrErr -PassThru -WindowStyle Hidden

$totalQueries = 50
$lastQuery = ""
$lastProgressAt = Get-Date
$nextNotice = (Get-Date).AddSeconds(30)
$deadline = (Get-Date).AddMinutes(25)

while (-not $instr.HasExited -and (Get-Date) -lt $deadline) {
    $lines = Receive-Job $logJob -ErrorAction SilentlyContinue
    if ($lines) { $lastProgressAt = Get-Date }
    foreach ($line in $lines) {
        if ($line -match "RUN\s+(\d+)/(\d+):\s*(.+)$") {
            $n = [int]$Matches[1]
            $t = [int]$Matches[2]
            $q = $Matches[3].Trim()
            $lastQuery = $q
            Write-Progress -Activity "Benchmark 50 truy vấn" `
                -Status "[$n/$t] $q" -PercentComplete (($n - 1) * 100 / $t)
            Write-Host ("[{0,2}/{1}] {2}" -f $n, $t, $q) -ForegroundColor Gray
        } elseif ($line -match "DONE\s+(\d+):\s*(\d+)ms results=(\d+)(.*)$") {
            $ms = [int]$Matches[2]
            $count = [int]$Matches[3]
            $extra = $Matches[4].Trim()
            $color = if ($extra -match "TIMEOUT|ERROR") { "Red" } elseif ($count -eq 0) { "DarkYellow" } else { "DarkGreen" }
            Write-Host ("        -> {0} ms, {1} kết quả {2}" -f $ms, $count, $extra) -ForegroundColor $color
        } elseif ($line -match "REPORT|SUMMARY") {
            Write-Host $line -ForegroundColor DarkCyan
        }
    }

    if ((Get-Date) -gt $nextNotice) {
        $idle = [int]((Get-Date) - $lastProgressAt).TotalSeconds
        if ($idle -ge 30 -and -not $instr.HasExited) {
            Write-Host ("   ... đang chờ '{0}' ({1}s không có tiến độ)" -f $lastQuery, $idle) -ForegroundColor DarkYellow
        }
        $nextNotice = (Get-Date).AddSeconds(60)
    }

    Start-Sleep -Milliseconds 400
}

# Vét nốt log còn lại rồi đóng job.
Start-Sleep -Seconds 1
Receive-Job $logJob -ErrorAction SilentlyContinue | ForEach-Object {
    if ($_ -match "REPORT|SUMMARY") { Write-Host $_ -ForegroundColor DarkCyan }
}
Stop-Job $logJob -ErrorAction SilentlyContinue
Remove-Job $logJob -Force -ErrorAction SilentlyContinue
Write-Progress -Activity "Benchmark 50 truy vấn" -Completed

if ($instr.HasExited) {
    $instr.WaitForExit()
}
$instrumentText = if (Test-Path $instrLog) { Get-Content $instrLog -Raw } else { "" }
if ($instrumentText -notmatch "OK \(1 test\)") {
    Write-Warning "Test không báo OK. Xem $instrLog và $instrErr."
    if ($instrumentText) { Write-Host ($instrumentText.Trim() | Select-Object -First 1) }
} else {
    Write-Host "Instrumentation: OK (1 test)" -ForegroundColor Green
}

$localJson = Join-Path $resultDir "benchmark-report.json"
$localMd = Join-Path $resultDir "benchmark-report.md"

Write-Host "== Kéo report ==" -ForegroundColor Cyan
$remoteDir = "/sdcard/Android/data/com.example.bookreader/files"
Invoke-Adb @("pull", "$remoteDir/benchmark-report.json", $localJson) | Out-Null
Invoke-Adb @("pull", "$remoteDir/benchmark-report.md", $localMd) | Out-Null

if (-not (Test-Path $localJson)) {
    Write-Warning "Không pull được external storage; thử đọc qua run-as..."
    & $adb -s $Serial exec-out run-as com.example.bookreader cat files/benchmark-report.json |
        Set-Content -Encoding UTF8 $localJson
    & $adb -s $Serial exec-out run-as com.example.bookreader cat files/benchmark-report.md |
        Set-Content -Encoding UTF8 $localMd
}

if (Test-Path $localJson) {
    $report = Get-Content $localJson -Raw | ConvertFrom-Json
    Write-Host ""
    Write-Host "== KẾT QUẢ ==" -ForegroundColor Green
    Write-Host ("Thiết bị       : " + $report.device)
    Write-Host ("Số truy vấn    : " + $report.queryCount)
    Write-Host ("Availability   : " + $report.metrics.availability + "/" + $report.queryCount)
    Write-Host ("Zero-result    : " + $report.metrics.zeroResult + "/" + $report.queryCount)
    $timeouts = if ($null -ne $report.metrics.timeouts) { $report.metrics.timeouts } else { 0 }
    $errors = if ($null -ne $report.metrics.errors) { $report.metrics.errors } else { 0 }
    Write-Host ("Timeouts       : " + $timeouts + "/" + $report.queryCount)
    Write-Host ("Errors         : " + $errors + "/" + $report.queryCount)
    $p50 = if ($null -ne $report.metrics.p50FirstResultMs) { "$($report.metrics.p50FirstResultMs) ms" } else { "UNKNOWN (khong co ket qua)" }
    $p95 = if ($null -ne $report.metrics.p95FirstResultMs) { "$($report.metrics.p95FirstResultMs) ms" } else { "UNKNOWN (khong co ket qua)" }
    Write-Host ("P50 first      : " + $p50)
    Write-Host ("P95 first      : " + $p95)
    Write-Host ("Max all-done   : " + $report.metrics.maxAllDoneMs + " ms")
    Write-Host ("Report JSON    : " + $localJson)
    Write-Host ("Report Markdown: " + $localMd)

    $unmeasured = @($report.runs | Where-Object { $_.totalCount -eq 0 })
    if ($unmeasured.Count -gt 0) {
        Write-Host ""
        Write-Host "Truy vấn 0 kết quả (xem zeroResultReason trong report):" -ForegroundColor Yellow
        $unmeasured | Select-Object -First 10 | ForEach-Object {
            Write-Host ("  - " + $_.query + " :: " + ($_.zeroResultReason -replace "`r?`n", " "))
        }
    }

    $broken = @($report.runs | Where-Object { $_.timedOut -eq $true -or $_.error })
    if ($broken.Count -gt 0) {
        Write-Host ""
        Write-Host "Truy vấn bị timeout/lỗi:" -ForegroundColor Red
        $broken | ForEach-Object {
            $why = if ($_.timedOut) { "TIMEOUT" } else { $_.error }
            Write-Host ("  - [" + $_.index + "] " + $_.query + " :: " + $why) -ForegroundColor Red
        }
    }
} else {
    Write-Warning "Không tìm thấy report. Xem logcat: adb logcat -s BOOKBENCH"
}

try { Invoke-Adb @("shell", "svc", "power", "stayon", "false") | Out-Null } catch { }
if ($transcriptOn) { try { Stop-Transcript | Out-Null } catch { } }
