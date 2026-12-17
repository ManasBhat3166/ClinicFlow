@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0Start-MediQueue.ps1" %*
if errorlevel 1 pause
endlocal
