@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0Initialize-ClinicDatabase.ps1" %*
pause
endlocal
