# Rapport de tests : TVPlayer One 4.0.0 Samsung et LG

Date : 27/12/2026.

**Important : aucun de ces tests n'a été fait sur un téléviseur.** Ils ont été faits dans un navigateur Chromium
sans écran, en simulant un écran 1920×1080 et la télécommande au clavier, avec des flux de test générés localement
(mires, aucun contenu tiers). Ils prouvent que l'interface, la navigation et la logique fonctionnent. Ils ne prouvent pas
la lecture AVPlay (Samsung) ni le lecteur natif LG, ni les performances réelles d'un téléviseur. Cela reste à faire pendant votre recette.

## 1. Résultats

| Série | Résultat |
|---|---|
| Tests unitaires (playlists M3U, libellés de qualité, liens autorisés, écran d'expiration, version Store sans licence, compatibilité CSS) | **6/6** |
| Parcours complet, version Store | **32/32** |
| Parcours complet, version hors store (écran d'expiration) | **5/5** |
| Erreurs JavaScript pendant les parcours | **0** |

## 2. Ce que vérifie le parcours Store

- Premier lancement, ajout d'une playlist Xtream, choix du mode.
- Mode Avancé : Direct, aperçu dans la liste, plein écran, zapping haut/bas, CH−, numéro direct.
- **Une seule connexion au fournisseur à la fois** pendant tout le parcours, coupures comprises (le serveur de test refuse une 2e connexion : 0 refus).
- Diagnostic vidéo : résolution lue sur le flux (3840×2160, H.264).
- Serveur qui coupe toutes les 6 s : reconnexion automatique, la lecture reprend.
- Chaîne hors service : message clair, pas d'écran noir.
- Lien UDP : message immédiat « non lisible sur ce téléviseur ».
- Coupure du réseau : message affiché, puis retour de la connexion signalé.
- Guide TV, Films (fiche, lecture, avance rapide cumulée), Séries, Recherche, Favoris.
- Réglages : Diagnostic vidéo, Diagnostic du catalogue, À propos, Configurer depuis mon téléphone, Mes playlists.
- Mode Simplifié, mode Récepteur (dernière chaîne en plein écran, liste par OK, flèche gauche avec « Continuer la TV » par défaut).

Version hors store : licence expirée → écran d'expiration, texte par défaut en français, texte du portail en arabe
de droite à gauche avec lien autorisé en QR code, touche Retour → proposition de quitter.

## 3. Mesures (navigateur, pas un téléviseur)

| Mesure | Résultat | Cible |
|---|---|---|
| Démarrage à vide | 159 ms (page complète 207 ms) | Samsung exige ≤ 10 s |
| Démarrage avec catalogue en cache | 67 à 76 ms | ≤ 2 s |
| Import Xtream (1 208 chaînes, 300 films, 40 séries) | 233 ms | — |
| Zapping jusqu'à la première image | 104 à 335 ms | — |
| Réponse aux touches | médiane 2 ms, 95 % sous 15 ms (181 appuis) | ≤ 100 ms |
| Processeur ralenti 6 fois : démarrage | 162 ms | — |
| Processeur ralenti 6 fois : touches | médiane 6 ms, 95 % sous 21 ms | ≤ 100 ms |
| Processeur ralenti 6 fois : zapping | 154 à 249 ms | — |
| Mémoire JavaScript (catalogue de 1 208 chaînes) | 6 Mo | Samsung : 300 à 380 Mo au total |

Le ralentissement du processeur donne une idée grossière d'un téléviseur d'entrée de gamme. Il ne remplace pas une mesure réelle.
Il n'existe pas de version Samsung ou LG précédente : il n'y a donc pas d'« avant » à comparer. La comparaison se fera
contre les autres lecteurs du téléviseur (voir `ultra-quality-tv.md`).

## 4. Captures

34 captures, toutes marquées « Capture : navigateur Chromium sans écran, simulation 1920×1080 – pas un téléviseur ».
Elles couvrent chaque écran des trois modes, les réglages, le diagnostic, la reconnexion, l'erreur de flux et l'écran d'expiration (français et arabe).

## 5. Paquets livrés

| Fichier | SHA-256 |
|---|---|
| ma.laplateforme.tvplayerone_4.0.0_all.ipk | 058f8951e4d7344c6a13fa7e319c80ab1d655cd52336d4dd09fa89946b755a05 |
| ma.laplateforme.tvplayerone.direct_4.0.0_all.ipk | 128a6e54ee414b784863cdb05d40c0ef82ff267427d0fb8bd1fc7b11b6646a5e |
| TVPlayerOne-4.0.0-store-NON-SIGNE.wgt | 25a89cec980e3d8412bc97d9f9e95dbac2974743b9a67df9bd0fc725da6e38e8 |
| TVPlayerOne-4.0.0-hors-store-NON-SIGNE.wgt | 588692a96e76d29fa25a887699d6f6fbecd2e5596417d6ec22d8875af1591d7c |

## 6. Ce qui reste à tester sur de vrais téléviseurs

1. Lecture AVPlay (Samsung) et lecteur natif LG : direct TS, direct HLS, films MP4/MKV, HEVC, 4K.
2. Zapping réel, reconnexion, stabilité sur 2 h.
3. Pistes audio, sous-titres, piste DTS seule.
4. Télécommande classique, Samsung Smart Remote, LG Magic Remote (pointeur et molette).
5. Démarrage à froid et mémoire sur un modèle 2020 d'entrée de gamme.
6. Libellés de qualité et diagnostic sur un écran 4K et un écran Full HD.
7. Économiseur d'écran coupé pendant la vidéo (Samsung).
8. Configuration par QR code et portail : dépend de l'ouverture du portail tvplayerone.laplateforme.ma.
