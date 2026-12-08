@echo off
REM One-click wrapper for the on-device 50-query benchmark.
REM Usage: tools\benchmark-device.cmd [adb-serial]
setlocal
set SCRIPT=%~dp0benchmark-device.ps1
if "%~1"=="" (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%"
) else (
    powershell -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%" -Serial "%~1"
)
exit /b %ERRORLEVEL%
