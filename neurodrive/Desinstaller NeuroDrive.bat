@echo off
setlocal EnableExtensions
chcp 65001 >nul
title Desinstallation de NeuroDrive
set "DEST=%LOCALAPPDATA%\Programs\NeuroDrive"

rem Le script s'execute depuis une copie temporaire pour pouvoir supprimer le dossier d'installation.
if /i not "%~dp0"=="%TEMP%\" (
  copy /y "%~f0" "%TEMP%\Desinstaller NeuroDrive.bat" >nul
  "%TEMP%\Desinstaller NeuroDrive.bat"
  exit /b
)

echo.
echo  Desinstallation de NeuroDrive : %DEST%
echo.
choice /c ON /m " Confirmer la desinstallation (O = oui, N = non) "
if errorlevel 2 exit /b 0

rem Arret de NeuroDrive (serveur) et de sa fenetre (profil de navigateur dedie dans data\navigateur)
powershell -NoProfile -NonInteractive -Command "Get-Process node -ErrorAction SilentlyContinue | Where-Object { $_.Path -like ($env:DEST + '*') } | Stop-Process -Force; Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | Where-Object { ($_.Name -eq 'msedge.exe' -or $_.Name -eq 'chrome.exe') -and $_.CommandLine -like ('*' + $env:DEST + '\data\navigateur*') } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }" >nul 2>nul
powershell -NoProfile -NonInteractive -Command "Remove-Item -LiteralPath (Join-Path ([Environment]::GetFolderPath('Desktop')) 'NeuroDrive.lnk'), (Join-Path ([Environment]::GetFolderPath('Programs')) 'NeuroDrive.lnk'), (Join-Path ([Environment]::GetFolderPath('Programs')) 'Desinstaller NeuroDrive.lnk'), (Join-Path ([Environment]::GetFolderPath('Startup')) 'NeuroDrive.lnk') -ErrorAction SilentlyContinue" >nul 2>nul

echo.
echo  Vos donnees (objectifs, sessions, journal, cartes) sont chiffrees dans %DEST%\data.
echo  Pensez a les exporter depuis Parametres ^> Donnees et confidentialite si vous souhaitez les garder ailleurs.
choice /c ON /m " Supprimer aussi les donnees (O = oui, N = non) "
if errorlevel 2 goto garder
timeout /t 2 /nobreak >nul
rd /s /q "%DEST%"
echo  NeuroDrive et ses donnees ont ete supprimes.
goto fin

:garder
timeout /t 2 /nobreak >nul
for /d %%D in ("%DEST%\*") do if /i not "%%~nxD"=="data" rd /s /q "%%D"
del /q "%DEST%\*.*" >nul 2>nul
echo  NeuroDrive a ete supprime. Les donnees sont conservees dans :
echo    %DEST%\data
echo  Une reinstallation les reprendra automatiquement.

:fin
echo.
pause
endlocal
