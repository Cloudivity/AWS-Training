#!/usr/bin/env sh
# Démarrage d'ArchiTASC (macOS / Linux)
cd "$(dirname "$0")" || exit 1
if ! command -v node >/dev/null 2>&1; then
  echo "Node.js 18 ou supérieur est requis : https://nodejs.org"
  exit 1
fi
( sleep 2; (xdg-open http://localhost:3000 || open http://localhost:3000) >/dev/null 2>&1 ) &
exec node server/index.js "$@"
