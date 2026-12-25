@echo off
rem NEETIITPro: stop the app on this computer (dev). It also stops the dev database container; STOP.cmd --keep-db leaves it running.
where node >nul 2>nul || (echo Node.js 20 or newer is required: https://nodejs.org & pause & exit /b 1)
node "%~dp0scripts\run.mjs" stop %*
if errorlevel 1 pause
