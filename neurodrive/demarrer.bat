@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
title NeuroDrive (console de diagnostic)
rem Lancement avec console visible (diagnostic). Usage courant : raccourci NeuroDrive (sans console).
set "NODE=%~dp0runtime\node.exe"
if exist "%NODE%" goto lancer
where node >nul 2>nul
if errorlevel 1 (
  echo.
  echo  Node.js est introuvable sur ce poste.
  echo  Utilisez le paquet d'installation complet NeuroDrive, ou installez Node.js 18+ : https://nodejs.org
  echo.
  pause
  exit /b 1
)
set "NODE=node"
:lancer
echo.
echo  NeuroDrive demarre. Son icone apparait dans la zone de notification.
echo  Fermer cette fenetre arrete NeuroDrive.
"%NODE%" "%~dp0server\index.js" --ouvrir %*
if errorlevel 1 pause
endlocal
