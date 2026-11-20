@echo off
chcp 65001 >nul
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo Node.js 18 ou superieur est requis : https://nodejs.org
  pause
  exit /b 1
)
echo Demarrage d'ArchiTASC... (fermez cette fenetre ou Ctrl+C pour arreter)
start "" /b cmd /c "timeout /t 2 /nobreak >nul && start http://localhost:3000"
node server\index.js %*
pause
