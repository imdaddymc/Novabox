@echo off
title Lodestar Web (online)
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo Node.js is not installed. Get the LTS version from https://nodejs.org and run this again.
  pause
  exit /b 1
)
where cloudflared >nul 2>nul
if errorlevel 1 (
  echo Installing Cloudflare's tunnel tool, one time only...
  winget install --id Cloudflare.cloudflared -e --accept-source-agreements --accept-package-agreements
  echo.
  echo Done. Close this window and double-click start-online.bat again.
  pause
  exit /b 0
)
where ffmpeg >nul 2>nul
if errorlevel 1 echo Tip: install ffmpeg ^(winget install ffmpeg^) so live .ts channels can be cast.
if "%LODESTAR_PASSWORD%"=="" (
  echo Your Lodestar link will be public, so pick a password for it.
  set /p LODESTAR_PASSWORD=Password: 
)
if "%LODESTAR_PASSWORD%"=="" ( echo A password is needed. & pause & exit /b 1 )
setx LODESTAR_PASSWORD "%LODESTAR_PASSWORD%" >nul
start "Lodestar server" /min cmd /c "set LODESTAR_PASSWORD=%LODESTAR_PASSWORD%&& node server.js"
echo.
echo Starting the tunnel. Look below for a line ending in .trycloudflare.com
echo That https link is your Lodestar address for today. Open it on any device.
echo Keep this window open. Closing it takes Lodestar offline.
echo.
cloudflared tunnel --no-autoupdate --url http://localhost:8080
