@echo off
setlocal
cd /d "%~dp0"
if not exist "target\words-app-0.2.0.jar" (
  call mvn.cmd package || exit /b 1
)
if not exist "frontend\node_modules\.bin\vite.cmd" (
  call npm.cmd --prefix frontend ci || exit /b 1
)
node scripts/probe.mjs api
if errorlevel 2 (
  echo Port 8787 is serving another application. Close it or change the API port before starting wordsApp.
  pause
  exit /b 1
)
if errorlevel 1 start "wordsApp API - 8787" java -jar target\words-app-0.2.0.jar
node scripts/probe.mjs web
if not errorlevel 1 (
  echo wordsApp frontend is already running: http://127.0.0.1:5173
  pause
  exit /b 0
)
echo Open the Local URL printed by Vite below.
call npm.cmd --prefix frontend run dev
pause
