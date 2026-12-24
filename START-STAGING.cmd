@echo off
rem NEETIITPro: build the production image and start local staging in Docker (http://localhost:8090).
where node >nul 2>nul || (echo Node.js 20 or newer is required: https://nodejs.org & pause & exit /b 1)
node "%~dp0scripts\run.mjs" start staging %*
if errorlevel 1 pause
