@echo off
setlocal EnableExtensions
chcp 65001 >nul
title Installation d'ArchiTASC
set "SRC=%~dp0"
set "DEST=%LOCALAPPDATA%\Programs\ArchiTASC"

echo.
echo  =====================================================
echo   Installation d'ArchiTASC
echo  =====================================================
echo   Dossier d'installation : %DEST%
echo   Aucun droit administrateur n'est necessaire.
echo.

if not exist "%SRC%runtime\node.exe" (
  echo  [ERREUR] runtime\node.exe est introuvable.
  echo  Decompressez entierement le paquet d'installation complet avant de lancer ce script.
  echo.
  pause
  exit /b 1
)

rem Arret d'une instance deja lancee depuis le dossier d'installation (mise a jour)
powershell -NoProfile -ExecutionPolicy Bypass -Command "Get-Process node -ErrorAction SilentlyContinue | Where-Object { $_.Path -like ($env:DEST + '*') } | Stop-Process -Force" >nul 2>nul

if not exist "%DEST%" mkdir "%DEST%"
echo  Copie des fichiers...
rem Le dossier data (base de donnees, documents) n'est jamais ecrase : une reinstallation conserve les donnees.
robocopy "%SRC%." "%DEST%" /E /XD "%SRC%data" /XF "Installer ArchiTASC.bat" /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 (
  echo  [ERREUR] La copie des fichiers a echoue.
  pause
  exit /b 1
)
if not exist "%DEST%\data" mkdir "%DEST%\data"

echo  Creation des raccourcis (Bureau et menu Demarrer)...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$w = New-Object -ComObject WScript.Shell; foreach ($d in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) { $s = $w.CreateShortcut((Join-Path $d 'ArchiTASC.lnk')); $s.TargetPath = (Join-Path $env:DEST 'demarrer.bat'); $s.WorkingDirectory = $env:DEST; $s.IconLocation = (Join-Path $env:DEST 'architasc.ico'); $s.Description = 'ArchiTASC - pilotage des dossiers d''architecture'; $s.WindowStyle = 7; $s.Save() }; $u = $w.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Programs')) 'Desinstaller ArchiTASC.lnk')); $u.TargetPath = (Join-Path $env:DEST 'Desinstaller ArchiTASC.bat'); $u.WorkingDirectory = $env:DEST; $u.Save()"

echo.
echo  Installation terminee.
echo  Un raccourci "ArchiTASC" est disponible sur le Bureau et dans le menu Demarrer.
echo.
choice /c ON /m " Lancer ArchiTASC maintenant (O = oui, N = non) "
if errorlevel 2 exit /b 0
start "" "%DEST%\demarrer.bat"
endlocal
