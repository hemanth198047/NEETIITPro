@echo off
rem NEETIITPro: double-click to build everything and start the app on this computer (dev). START.cmd staging also works.
where node >nul 2>nul || (echo Node.js 20 or newer is required: https://nodejs.org & pause & exit /b 1)
node "%~dp0scripts\run.mjs" start %*
if errorlevel 1 pause
