# TVPlayer One 4.1.0 pour Samsung Smart TV (Tizen) et LG Smart TV (webOS)

Socle commun HTML/CSS/JS, même identité que TVPlayer One Android. Depuis la 4.1.0, tous les écrans suivent les 27 maquettes premium validées le 27/12 à 20:28.
La version Android est dans les autres branches de ce dépôt et n'est pas touchée par cette branche.

## Deux versions, un seul code
| | Store | Hors store |
|---|---|---|
| Construction | `npm run build` | `LICENSED=1 npm run build` |
| Samsung | `TVPOneLpMa.TVPlayerOne` | `TVPOneLpDr.TVPlayerOne` |
| LG | `ma.laplateforme.tvplayerone` | `ma.laplateforme.tvplayerone.direct` |
| Licence, essai, écran d'expiration | Absents du code compilé | Présents |

## Commandes
```
npm ci
npm run test:unit                  # tests unitaires
npm run build                      # dist/web, dist/tizen, dist/webos
node tools/package.mjs             # IPK LG (ares-package) + WGT Samsung non signé dans out/pkg
PROFILE=<profil> sh tools/sign-tizen.sh   # signature Samsung avec votre certificat
sh tests/e2e/all.sh                # parcours complet dans un navigateur (pas un téléviseur), captures dans out/e2e
```

## Organisation
- `src/core` stockage, configuration, sécurité · `src/data` M3U, Xtream, portails, guide, licence, portail
- `src/player` AVPlay (Samsung), HTML5 + hls.js + mpegts.js (LG), Ultra Quality, diagnostic
- `src/ui` écrans, navigation télécommande et Magic Remote, trois modes
- `platform/tizen`, `platform/webos` manifestes et icônes
- `docs/` contrat portail, matrice de compatibilité, installation en mode développeur, rapport de tests,
  Ultra Quality, dossiers stores

Aucune soumission aux stores sans la recette et la validation explicite d'Adil sur de vrais téléviseurs.
