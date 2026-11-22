#!/usr/bin/env sh
# Démarrage d'ArchiTASC (macOS / Linux) : ouvre le navigateur une fois le serveur prêt.
cd "$(dirname "$0")" || exit 1
NODE=node
[ -x runtime/node ] && NODE=./runtime/node
if ! command -v "$NODE" >/dev/null 2>&1; then
  echo "Node.js 18 ou supérieur est requis : https://nodejs.org"
  exit 1
fi
exec "$NODE" server/index.js --ouvrir "$@"
