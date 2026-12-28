@echo off
setlocal
cd /d "%~dp0"

set "JAR=target\words-app-0.3.0.jar"
set "PORT=%WORDS_PORT%"
if "%PORT%"=="" set "PORT=8787"

if not exist "src\main\resources\static\index.html" (
  echo [x] Frontend build missing: src\main\resources\static\index.html
  echo     Run: npm.cmd --prefix frontend ci
  echo          npm.cmd --prefix frontend run build
  pause
  exit /b 1
)

if not exist "%JAR%" (
  echo [*] Building backend and packaging the frontend, this may take a few minutes...
  call mvn.cmd package
  if errorlevel 1 (
    echo [x] Maven build failed. See the error output above and retry.
    pause
    exit /b 1
  )
)
if not exist "%JAR%" (
  echo [x] %JAR% was not found after the build. Check the Maven configuration.
  pause
  exit /b 1
)

where node >nul 2>nul
if errorlevel 1 (
  echo [x] Node.js was not found. Install Node.js 22.12+ and add it to PATH.
  pause
  exit /b 1
)

node scripts\probe.mjs api
set "API=%errorlevel%"
if "%API%"=="2" (
  echo [x] Port %PORT% is serving another application. Close it or set WORDS_PORT and retry.
  pause
  exit /b 1
)
if "%API%"=="0" (
  echo wordsApp is already running: http://127.0.0.1:%PORT%
  exit /b 0
)

if not exist "data" mkdir "data"
echo [*] Starting wordsApp: http://127.0.0.1:%PORT%
start "wordsApp - %PORT%" /D "%~dp0" cmd /c "java -jar %JAR% > data\words-app.log 2>&1"
node scripts\probe.mjs wait
if errorlevel 1 (
  echo [x] wordsApp failed to start. Recent log:
  node scripts\probe.mjs log
  echo     Full log: data\words-app.log
  pause
  exit /b 1
)
echo [ok] wordsApp is running: http://127.0.0.1:%PORT%
echo      Log: data\words-app.log
echo      Close the "wordsApp - %PORT%" window to stop the application.
exit /b 0
