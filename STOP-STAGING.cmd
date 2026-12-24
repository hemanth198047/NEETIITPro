@echo off
rem NEETIITPro: stop local staging (its data is kept).
where node >nul 2>nul || (echo Node.js 20 or newer is required: https://nodejs.org & pause & exit /b 1)
node "%~dp0scripts\run.mjs" stop staging %*
if errorlevel 1 pause
