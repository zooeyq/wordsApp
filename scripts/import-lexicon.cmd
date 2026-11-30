@echo off
rem Import data\lexicon.sql into the H2 database. Run once, with wordsApp stopped
rem (H2 is a single-writer database: two processes on the same file fail with
rem "The file is locked").
rem
rem Usage: scripts\import-lexicon.cmd
setlocal
cd /d "%~dp0.."

set "H2=%USERPROFILE%\.m2\repository\com\h2database\h2\2.4.240\h2-2.4.240.jar"
if not exist "%H2%" (
  echo [x] H2 driver not found: %H2%
  echo     Run "mvn package" once so Maven downloads the dependency.
  exit /b 1
)
if not exist "data\lexicon.sql" (
  echo [x] data\lexicon.sql not found.
  echo     Run: node scripts\build-ecdict.mjs --csv data\ecdict.csv
  exit /b 1
)

echo Importing data\lexicon.sql ...
rem The app never sets a datasource user, so the database has no named user:
rem connect without -user/-password (passing -user sa fails with
rem "Wrong user name or password").
java -cp "%H2%" org.h2.tools.RunScript -url "jdbc:h2:file:./data/words" -script data\lexicon.sql
if errorlevel 1 (
  echo [x] import failed
  exit /b 1
)
echo [ok] done
