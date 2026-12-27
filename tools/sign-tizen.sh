#!/bin/sh
# Signature du WGT Samsung avec le profil de certificat Samsung du développeur (créé dans Tizen Studio >
# Certificate Manager, avec son compte Samsung et l'identifiant DUID de chaque téléviseur de test).
# Aucun mot de passe ni certificat n'est stocké dans ce dépôt.
#   PROFILE=nom_du_profil sh tools/sign-tizen.sh
set -e
: "${PROFILE:?Indiquez le nom du profil de certificat Samsung : PROFILE=... sh tools/sign-tizen.sh}"
cd "$(dirname "$0")/.."
VERSION=$(node -p "require('./package.json').version")
mkdir -p out/pkg
tizen package -t wgt -s "$PROFILE" -o out/pkg -- dist/tizen
mv out/pkg/TVPlayerOne.wgt "out/pkg/TVPlayerOne-$VERSION.wgt" 2>/dev/null || true
ls -la out/pkg/*.wgt
