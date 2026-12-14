@echo off
set "CLI=%LOCALAPPDATA%\Programs\Kailash Tunnel Client\kailash-tunnel-client.exe"
"%CLI%" install --user
exit /b %ERRORLEVEL%
