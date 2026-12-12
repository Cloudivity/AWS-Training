#!/usr/bin/env bash
# Crée VOTRE clé de signature pour la version optimisée de MY COPILOT, puis keystore.properties.
# À lancer une seule fois, sur votre poste. Conservez la clé et ses mots de passe en lieu sûr :
# sans elle, aucune mise à jour de l'application installée ne sera possible.
set -euo pipefail
cd "$(dirname "$0")/.."
STORE="${1:-../mycopilot-release.jks}"
if [ -e "$STORE" ]; then echo "La clé $STORE existe déjà : rien n'est modifié." >&2; exit 1; fi
read -rsp "Mot de passe de la clé (8 caractères minimum) : " PW; echo
read -rsp "Confirmez : " PW2; echo
[ "$PW" = "$PW2" ] || { echo "Les mots de passe diffèrent." >&2; exit 1; }
[ "${#PW}" -ge 8 ] || { echo "Mot de passe trop court." >&2; exit 1; }
keytool -genkeypair -v -keystore "$STORE" -storetype PKCS12 -alias mycopilot -keyalg RSA -keysize 4096 \
  -validity 10000 -dname "CN=MY COPILOT" -storepass "$PW" -keypass "$PW"
umask 077
cat > keystore.properties <<PROPS
storeFile=$STORE
storePassword=$PW
keyAlias=mycopilot
keyPassword=$PW
PROPS
echo "Clé créée : $STORE ; keystore.properties écrit (non versionné)."
echo "Compilez avec : ./gradlew assembleRelease"
