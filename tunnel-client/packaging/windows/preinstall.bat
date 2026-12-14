@echo off
set "CLI=%LOCALAPPDATA%\Programs\Kailash Tunnel Client\kailash-tunnel-client.exe"
if not exist "%CLI%" exit /b 0
"%CLI%" prepare-upgrade
exit /b %ERRORLEVEL%
