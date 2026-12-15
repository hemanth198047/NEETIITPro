@echo off
rem NEETIITPro: double-click this file (or run it) to compile everything and start the application.
where node >nul 2>nul || (echo Node.js 20 or newer is required: https://nodejs.org & pause & exit /b 1)
node "%~dp0scripts\run.mjs" start %*
if errorlevel 1 pause
