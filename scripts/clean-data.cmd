@echo off
rem Delete regenerable files under data\ (the running database is never touched).
rem Usage:  scripts\clean-data.cmd           intermediates only
rem         scripts\clean-data.cmd backups also drop words.before-*.mv.db
setlocal
cd /d "%~dp0.."

echo [*] removing regenerable intermediates under data\
for %%f in (ecdict.excel.csv lexicon.excel.csv lexicon.sql) do (
  if exist "data\%%f" (
    del /q "data\%%f" >nul 2>&1
    if exist "data\%%f" (echo [-] data\%%f is locked, close Excel first) else (echo [+] deleted data\%%f)
  )
)

if /i "%~1"=="backups" (
  for %%f in (data\words.before-*.mv.db) do (
    if exist "%%f" (del /q "%%f" >nul 2>&1 & echo [+] deleted %%f)
  )
)

echo.
echo [i] kept: data\words.mv.db  data\ecdict.csv  data\cmudict.dict  data\lexicon.tsv  data\mailbox.txt
echo [i] rebuild the import files with:
echo     node scripts\build-ecdict.mjs --csv data\ecdict.csv --out data\lexicon.tsv --sql data\lexicon.sql --cmu data\cmudict.dict
echo     scripts\import-lexicon.cmd
endlocal
