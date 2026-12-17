#!/usr/bin/env sh
# NeuroDrive hors Windows (developpement) : integrations Windows simulees.
cd "$(dirname "$0")" && exec node server/index.js --ouvrir "$@"
