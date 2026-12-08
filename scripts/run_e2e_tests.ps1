# scripts/run_e2e_tests.ps1
# BookReader 4-Tier E2E Test Suite Runner & Summary Table Generator
[CmdletBinding()]
param(
    [string]$JdkPath = "C:\Users\Dell\android-toolchain\jdk-21",
    [string]$ProjectDir = "C:\Users\Dell\BookReader"
)

$ErrorActionPreference = "Continue"

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "         BookReader 4-Tier E2E Test Suite Runner          " -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

# 1. Ensure JAVA_HOME is set
if (-not (Test-Path $JdkPath)) {
    Write-Error "JDK 21 not found at '$JdkPath'. Please verify android-toolchain path."
    exit 1
}
$env:JAVA_HOME = $JdkPath
Write-Host "[1/3] Configured JAVA_HOME: $env:JAVA_HOME" -ForegroundColor Green

# 2. Run Gradle test task
Set-Location $ProjectDir
Write-Host "[2/3] Executing Gradle command: gradlew.bat :app:testDebugUnitTest --continue" -ForegroundColor Green
$startTime = [System.Diagnostics.Stopwatch]::StartNew()

$gradleOutput = cmd.exe /c "set JAVA_HOME=$JdkPath&& cd $ProjectDir && gradlew.bat :app:testDebugUnitTest --continue" 2>&1
$exitCode = $LASTEXITCODE
$startTime.Stop()

Write-Host "      Gradle task finished in $($startTime.Elapsed.TotalSeconds.ToString('F1'))s (Exit code: $exitCode)" -ForegroundColor $(if ($exitCode -eq 0) { "Green" } else { "Yellow" })

if ($exitCode -ne 0) {
    Write-Host "`n----- Gradle Execution Output -----" -ForegroundColor Yellow
    $gradleOutput | ForEach-Object { Write-Host $_ }
    Write-Host "-----------------------------------`n" -ForegroundColor Yellow
}

# 3. Parse and Format Tier-by-Tier Summary Table
Write-Host "`n[3/3] Parsing Test Results..." -ForegroundColor Green
$resultsDir = Join-Path $ProjectDir "app\build\test-results\testDebugUnitTest"

if (-not (Test-Path $resultsDir)) {
    Write-Error "Test results directory not found at '$resultsDir'. Gradle test execution may have failed before running tests."
    exit 1
}

$xmlFiles = Get-ChildItem -Path $resultsDir -Filter "TEST-*.xml"
$summary = @()
$totalTests = 0
$totalFailures = 0
$totalErrors = 0
$totalSkipped = 0

foreach ($file in $xmlFiles) {
    [xml]$xml = Get-Content $file.FullName
    $suite = $xml.testsuite
    $suiteName = $suite.name
    $tests = [int]$suite.tests
    $failures = [int]$suite.failures
    $errors = [int]$suite.errors
    $skipped = [int]$suite.skipped
    $time = [double]$suite.time

    $totalTests += $tests
    $totalFailures += $failures
    $totalErrors += $errors
    $totalSkipped += $skipped

    $tier = switch -Regex ($suiteName) {
        "Tier1" { "Tier 1: Feature Coverage" }
        "Tier2" { "Tier 2: Boundary & Corner" }
        "Tier3" { "Tier 3: Cross-Feature Integration" }
        "Tier4" { "Tier 4: Real-World Scenarios" }
        default { "Unit: " + ($suiteName -split '\.')[-1] }
    }

    $passed = $tests - $failures - $errors - $skipped
    $status = if ($failures -eq 0 -and $errors -eq 0) { "PASS" } else { "FAIL" }

    $summary += [PSCustomObject]@{
        Tier = $tier
        Suite = ($suiteName -split '\.')[-1]
        Tests = $tests
        Passed = $passed
        Failures = $failures
        Errors = $errors
        Time = "$($time.ToString('F2'))s"
        Status = $status
    }
}

Write-Host "`n==========================================================================================" -ForegroundColor Cyan
Write-Host "                                   E2E TEST SUMMARY TABLE                                 " -ForegroundColor Cyan
Write-Host "==========================================================================================" -ForegroundColor Cyan

# Output formatted table
$summary | Format-Table -Property Tier, Suite, Tests, Passed, Failures, Errors, Time, Status -AutoSize | Out-String | Write-Host

Write-Host "------------------------------------------------------------------------------------------" -ForegroundColor DarkGray
Write-Host "TOTAL: $totalTests tests | PASSED: $($totalTests - $totalFailures - $totalErrors - $totalSkipped) | FAILED: $($totalFailures + $totalErrors) | SKIPPED: $totalSkipped" -ForegroundColor $(if ($totalFailures -eq 0 -and $totalErrors -eq 0) { "Green" } else { "Red" })
Write-Host "==========================================================================================`n" -ForegroundColor Cyan

if ($totalFailures -gt 0 -or $totalErrors -gt 0) {
    Write-Error "Test suite completed with failures ($totalFailures failures, $totalErrors errors)."
    exit 1
}

Write-Host "SUCCESS: All tests passed with 0 errors!" -ForegroundColor Green
exit 0
