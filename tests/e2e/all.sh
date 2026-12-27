#!/bin/sh
# Parcours complet : variante Store puis variante hors store (écran d'expiration). Résultats dans out/e2e/.
set -e
cd "$(dirname "$0")/../.."
rm -rf out/e2e
LICENSED=1 node tools/build.mjs && PHASE=licensed node tests/e2e/run.mjs || echo "phase hors store : échecs"
node tools/build.mjs && PHASE=store node tests/e2e/run.mjs
