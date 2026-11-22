@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
title ArchiTASC
rem Utilise le Node.js embarque (paquet d'installation complet), sinon celui du poste.
set "NODE=%~dp0runtime\node.exe"
if exist "%NODE%" goto lancer
where node >nul 2>nul
if errorlevel 1 (
  echo.
  echo  Node.js est introuvable sur ce poste.
  echo  Utilisez le paquet d'installation complet ArchiTASC, ou installez Node.js 18+ : https://nodejs.org
  echo.
  pause
  exit /b 1
)
set "NODE=node"
:lancer
echo.
echo  ArchiTASC demarre et s'ouvre dans votre navigateur.
echo  Gardez cette fenetre ouverte pendant l'utilisation ; fermez-la pour arreter l'application.
"%NODE%" "%~dp0server\index.js" --ouvrir %*
if errorlevel 1 pause
endlocal
