@echo off
setlocal EnableExtensions
chcp 65001 >nul
title Desinstallation d'ArchiTASC
set "DEST=%LOCALAPPDATA%\Programs\ArchiTASC"

rem Le script s'execute depuis une copie temporaire pour pouvoir supprimer le dossier d'installation.
if /i not "%~dp0"=="%TEMP%\" (
  copy /y "%~f0" "%TEMP%\Desinstaller ArchiTASC.bat" >nul
  "%TEMP%\Desinstaller ArchiTASC.bat"
  exit /b
)

echo.
echo  Desinstallation d'ArchiTASC : %DEST%
echo.
choice /c ON /m " Confirmer la desinstallation (O = oui, N = non) "
if errorlevel 2 exit /b 0

powershell -NoProfile -ExecutionPolicy Bypass -Command "Get-Process node -ErrorAction SilentlyContinue | Where-Object { $_.Path -like ($env:DEST + '*') } | Stop-Process -Force" >nul 2>nul
powershell -NoProfile -ExecutionPolicy Bypass -Command "Remove-Item -LiteralPath (Join-Path ([Environment]::GetFolderPath('Desktop')) 'ArchiTASC.lnk'), (Join-Path ([Environment]::GetFolderPath('Programs')) 'ArchiTASC.lnk'), (Join-Path ([Environment]::GetFolderPath('Programs')) 'Desinstaller ArchiTASC.lnk') -ErrorAction SilentlyContinue" >nul 2>nul

echo.
choice /c ON /m " Supprimer aussi les donnees (base, PDF publies, comptes rendus) (O = oui, N = non) "
if errorlevel 2 goto garder
rd /s /q "%DEST%"
echo  ArchiTASC et ses donnees ont ete supprimes.
goto fin

:garder
for /d %%D in ("%DEST%\*") do if /i not "%%~nxD"=="data" rd /s /q "%%D"
del /q "%DEST%\*.*" >nul 2>nul
echo  ArchiTASC a ete supprime. Les donnees sont conservees dans :
echo    %DEST%\data
echo  Une reinstallation les reprendra automatiquement.

:fin
echo.
pause
endlocal
