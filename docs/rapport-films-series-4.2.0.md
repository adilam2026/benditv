# Rapport de tests : TVPlayer One 4.2.0 Samsung et LG, Films et Séries

Date : 28/12/2026. Refonte de la navigation Films/Séries suivant les maquettes validées le 28/12 à 21:12.

**Important : aucun de ces tests n'a été fait sur un téléviseur ni sur une Mi Box.** Ils ont été faits dans un navigateur
Chromium sans écran, avec la télécommande simulée au clavier et un faux serveur Xtream local. Ils prouvent l'interface, la
navigation et la logique. Ils ne remplacent pas la recette sur un Samsung et un LG réels, ni la mesure sur un vieux téléviseur.

## 1. Résultats

| Série | Résultat |
|---|---|
| Tests unitaires | **6/6** |
| Nouveau parcours Films/Séries (gros catalogue) | **46/46** |
| Parcours complet de non-régression, version Store | **33/33** |
| Parcours complet de non-régression, version hors store | **5/5** |
| Mise en page TV en direct en 720p, 1080p et 4K | **39/39** |
| Erreurs JavaScript | **0** |

## 2. Catalogue de test

Faux serveur Xtream volontairement lourd : 480 catégories de films dans un ordre imposé par le serveur (10 noms arabes en tête,
noms français très longs, 10 catégories vides à la fin), 30 000 films avec année et affiche, 120 catégories et 6 000 séries.

## 3. Ce qui a été vérifié

**Catégories**
- Les 470 catégories non vides du serveur sont toutes affichées, dans l'ordre du serveur ; les 10 vides sont masquées.
- Nombre de titres à côté de chaque catégorie.
- Catégories « Pour vous » en tête : Tous les contenus, Favoris, Récemment ajoutés, Reprendre la lecture, Récemment regardés.
  Une catégorie vide est masquée. « Tendances » n'est pas affichée, car le serveur ne donne pas de donnée fiable pour la calculer.
- Recherche de catégorie avec le clavier TV (latin, arabe, chiffres) : « افلام » sans hamza trouve les 10 catégories « أفلام … »,
  « MA » en trouve 14.

**Télécommande**
- Haut/Bas dans les catégories : la grille suit sans appui sur OK. OK ou Droite entre dans la grille.
- Retour ou Gauche (première colonne) dans la grille : retour à la catégorie sélectionnée.
- Gauche ou Retour dans les catégories : menu principal déployé ; Retour dans ce menu revient aux Films, jamais à l'Accueil.
- CH ▲▼ : page par page dans les catégories et dans la grille.
- Même catégorie et même affiche au retour dans Films, après un passage par l'Accueil, et après un redémarrage.
- Retour du lecteur et de la fiche : même position ; Reprendre et Récemment regardés apparaissent aussitôt.
- Actualisation du catalogue en arrière-plan sans perte du focus.

**Mode Simplifié**
- Aucun menu latéral, mais toutes les catégories du serveur et les catégories « Pour vous ».
- Affiches plus grandes (5 colonnes), position mémorisée, Retour depuis les catégories vers les quatre rubriques.

**Mise en page**
- Aucun chevauchement ni débordement à 1280×720, 1920×1080 et 3840×2160, en Avancé et en Simplifié.
- Noms arabes affichés de droite à gauche, noms longs coupés proprement.
- Sélection en rouge du logo.

## 4. Mesures (navigateur, pas un téléviseur)

| Mesure | Résultat |
|---|---|
| Films, premier chargement (30 000 films) | 1 297 ms, **1 seule requête** au serveur |
| Séries, premier chargement (6 000 séries) | 2 177 ms, 1 requête de catégories + 1 requête de séries |
| Requêtes simultanées au serveur | jamais plus d'une |
| Changer de catégorie | 13 à 28 ms, **aucune requête** au serveur |
| Éléments dans la page | 18 affiches et 15 lignes de catégories, quel que soit le catalogue |
| Affiches | aucune image pendant un défilement rapide ; 24 images à l'arrêt après 10 lignes traversées |
| Mémoire JavaScript (36 000 titres indexés) | 10 Mo |

Processeur ralenti 6 fois, pour approcher une vieille Mi Box ou un téléviseur de 2018 :

| Mesure | Résultat |
|---|---|
| Ouvrir Films avec le catalogue en mémoire locale | 743 ms |
| Touches dans la grille | médiane 7 ms, 95 % sous 20 ms |
| Touches dans les catégories | médiane 8 ms, 95 % sous 19 ms |
| Ouvrir une catégorie | 24 à 74 ms |

## 5. Comment c'est fait

- Le catalogue complet des films (puis des séries) est demandé une seule fois, gardé sur le téléviseur et classé par catégorie.
  Changer de catégorie ne recontacte plus le serveur. L'actualisation se fait en arrière-plan, une requête à la fois.
- Seules les affiches visibles existent dans la page, et leurs images ne sont demandées qu'une fois le défilement arrêté.
- Les playlists, favoris, reprises, historique et réglages existants ne sont pas modifiés par la mise à jour.

## 6. Reste à faire pendant ta recette

- Essai sur un Samsung et un LG réels, avec ta vraie playlist : temps de chargement, fluidité, affiches.
- Le WGT Samsung doit être signé avec ton certificat avant installation (voir `installation-mode-developpeur.md` de la 4.1.0).
- Aucune soumission aux stores Samsung ou LG avant ta validation.
