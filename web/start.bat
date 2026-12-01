@echo off
title Lodestar Web
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo Node.js is not installed. Get the LTS version from https://nodejs.org and run this again.
  pause
  exit /b 1
)
where ffmpeg >nul 2>nul
if errorlevel 1 echo Tip: install ffmpeg ^(winget install ffmpeg^) so live .ts channels can be cast.
start "" http://localhost:8080
node server.js
pause
