@echo off
rem NEETIITPro: start the app (if needed), install the mobile app and start Expo; scan the QR code with Expo Go.
where node >nul 2>nul || (echo Node.js 20 or newer is required: https://nodejs.org & pause & exit /b 1)
node "%~dp0scripts\run.mjs" mobile %*
if errorlevel 1 pause
