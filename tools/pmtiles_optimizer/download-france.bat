@echo off
setlocal
title FloraPin - Telechargement France PMTiles
set "SCRIPT_DIR=%~dp0"
if not exist "%SCRIPT_DIR%data" mkdir "%SCRIPT_DIR%data"

if not exist "%SCRIPT_DIR%bin\pmtiles.exe" (
  echo [Erreur] bin\pmtiles.exe est introuvable.
  pause
  exit /b 1
)

echo Recherche du dernier build Protomaps...
for /f "usebackq delims=" %%B in (`python -c "import urllib.request, json; req=urllib.request.Request('https://build-metadata.protomaps.dev/builds.json', headers={'User-Agent':'FloraPin'}); b=json.loads(urllib.request.urlopen(req, timeout=20).read()); print(b[-1]['key'])"`) do set "LATEST_KEY=%%B"

if "%LATEST_KEY%"=="" (
  echo [Erreur] Impossible de recuperer la date du dernier build Protomaps.
  pause
  exit /b 1
)

echo Telechargement de la France metropolitaine depuis https://build.protomaps.com/%LATEST_KEY% (z0-z14, ~4,5 Go)...
"%SCRIPT_DIR%bin\pmtiles.exe" extract "https://build.protomaps.com/%LATEST_KEY%" "%SCRIPT_DIR%data\france.pmtiles" --bbox=-5.14,41.33,9.56,51.10 --maxzoom=14 --download-threads=8

echo.
if %errorlevel%==0 (
  echo Termine ! Fichier disponible dans : %SCRIPT_DIR%data\france.pmtiles
) else (
  echo Le telechargement a echoue (code %errorlevel%).
)
pause
