@echo off
setlocal EnableExtensions
chcp 65001 >nul
title Installation de NeuroDrive
set "SRC=%~dp0"
set "DEST=%LOCALAPPDATA%\Programs\NeuroDrive"

echo.
echo  =====================================================
echo   Installation de NeuroDrive
echo   Assistant de motivation et d'apprentissage
echo  =====================================================
echo   Dossier d'installation : %DEST%
echo   Aucun droit administrateur n'est necessaire.
echo.

if not exist "%SRC%runtime\node.exe" (
  echo  [ERREUR] runtime\node.exe est introuvable.
  echo  Decompressez entierement le paquet d'installation avant de lancer ce script.
  echo.
  pause
  exit /b 1
)

rem Arret d'une instance deja lancee depuis le dossier d'installation (mise a jour)
powershell -NoProfile -NonInteractive -Command "Get-Process node -ErrorAction SilentlyContinue | Where-Object { $_.Path -like ($env:DEST + '*') } | Stop-Process -Force" >nul 2>nul

if not exist "%DEST%" mkdir "%DEST%"
echo  Copie des fichiers...
rem Le dossier data (donnees chiffrees, cle) n'est jamais ecrase : une reinstallation conserve les donnees.
robocopy "%SRC%." "%DEST%" /E /XD "%SRC%data" /XF "Installer NeuroDrive.bat" /NFL /NDL /NJH /NJS /NP >nul
if errorlevel 8 (
  echo  [ERREUR] La copie des fichiers a echoue.
  pause
  exit /b 1
)
if not exist "%DEST%\data" mkdir "%DEST%\data"
rem Ancien lanceur VBScript de la version 1.0.0 (remplace par runtime\node.exe --lanceur)
if exist "%DEST%\NeuroDrive.vbs" del /q "%DEST%\NeuroDrive.vbs"

echo  Creation des raccourcis (Bureau et menu Demarrer)...
powershell -NoProfile -NonInteractive -Command "$w = New-Object -ComObject WScript.Shell; $q = [char]34; $node = Join-Path $env:DEST 'runtime\node.exe'; $srv = $q + (Join-Path $env:DEST 'server\index.js') + $q; foreach ($d in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) { $s = $w.CreateShortcut((Join-Path $d 'NeuroDrive.lnk')); $s.TargetPath = $node; $s.Arguments = $srv + ' --lanceur --ouvrir'; $s.WindowStyle = 7; $s.WorkingDirectory = $env:DEST; $s.IconLocation = (Join-Path $env:DEST 'neurodrive.ico'); $s.Description = 'NeuroDrive - assistant de motivation et d''apprentissage'; $s.Save() }; $u = $w.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Programs')) 'Desinstaller NeuroDrive.lnk')); $u.TargetPath = (Join-Path $env:DEST 'Desinstaller NeuroDrive.bat'); $u.WorkingDirectory = $env:DEST; $u.Save()"

echo.
echo  NeuroDrive peut demarrer discretement a l'ouverture de session Windows :
echo  il affiche alors son icone dans la zone de notification et ses rappels,
echo  selon vos reglages (horaires silencieux, desactivation possible a tout moment).
choice /c ON /m " Demarrer NeuroDrive avec Windows (O = oui, N = non) "
if errorlevel 2 goto sansauto
powershell -NoProfile -NonInteractive -Command "$w = New-Object -ComObject WScript.Shell; $q = [char]34; $s = $w.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Startup')) 'NeuroDrive.lnk')); $s.TargetPath = (Join-Path $env:DEST 'runtime\node.exe'); $s.Arguments = $q + (Join-Path $env:DEST 'server\index.js') + $q + ' --lanceur --arriere-plan'; $s.WindowStyle = 7; $s.WorkingDirectory = $env:DEST; $s.IconLocation = (Join-Path $env:DEST 'neurodrive.ico'); $s.Description = 'NeuroDrive en arriere-plan'; $s.Save()"
echo  Demarrage automatique active (modifiable dans Parametres ^> Demarrage).
goto suite
:sansauto
powershell -NoProfile -NonInteractive -Command "Remove-Item -LiteralPath (Join-Path ([Environment]::GetFolderPath('Startup')) 'NeuroDrive.lnk') -ErrorAction SilentlyContinue" >nul 2>nul
:suite

echo.
echo  Installation terminee.
echo  Un raccourci "NeuroDrive" est disponible sur le Bureau et dans le menu Demarrer.
echo.
choice /c ON /m " Lancer NeuroDrive maintenant (O = oui, N = non) "
if errorlevel 2 exit /b 0
start "" /min "%DEST%\runtime\node.exe" "%DEST%\server\index.js" --lanceur --ouvrir
endlocal
