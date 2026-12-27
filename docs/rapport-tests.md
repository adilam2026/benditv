# Rapport de tests : TVPlayer One 4.1.0 Samsung et LG

Date : 27/12/2026.

**Important : aucun de ces tests n'a été fait sur un téléviseur.** Ils ont été faits dans un navigateur Chromium
sans écran, en simulant un écran 1920×1080 et la télécommande au clavier, avec des flux de test générés localement
(mires, aucun contenu tiers). Ils prouvent que l'interface, la navigation et la logique fonctionnent. Ils ne prouvent pas
la lecture AVPlay (Samsung) ni le lecteur natif LG, ni les performances réelles d'un téléviseur. Cela reste à faire pendant votre recette.

## 1. Résultats

| Série | Résultat |
|---|---|
| Tests unitaires (playlists M3U, libellés de qualité, liens autorisés, écran d'expiration, version Store sans licence, compatibilité CSS) | **6/6** |
| Parcours complet, version Store | **33/33** |
| Parcours complet, version hors store (écran d'expiration) | **5/5** |
| Mise en page TV en direct en 720p, 1080p et 4K | **39/39** |
| Erreurs JavaScript pendant les parcours | **0** |

## 1 bis. Version 4.1.0 : écrans premium validés (27/12 à 20:28)

Tous les écrans suivent désormais les 27 maquettes premium validées (« One » en rouge du logo). Le parcours automatique
a été adapté aux nouveaux écrans, puis rejoué en entier. Toujours dans un navigateur, pas sur un téléviseur.

| Écran | Ce qui change |
|---|---|
| Accueil et ajout de playlist | Trois choix (Lien M3U, Xtream Codes, Portail), carte « Depuis votre téléphone », champs en verre dépoli |
| Choix du mode | Trois cartes illustrées, « Recommandé » sur Simplifié |
| Mode Simplifié | Quatre grandes tuiles, puis liste puis fiche, sans accueil cinéma |
| Mode Avancé | Menu fixe à huit rubriques (Guide TV ajouté), accueil « À la une », derniers ajouts |
| Direct plein écran | Bandeau de chaîne, pastilles de qualité mesurées, OK = liste des chaînes par-dessus l'image, ◀ = menu (favori, audio, sous-titres, guide, diagnostic) |
| Lecteur film / série | Barre de progression rouge, ±10 s, audio et sous-titres visibles, bouton Épisodes |
| Guide TV | Grille sur 2 heures, ligne de l'heure actuelle |
| Récepteur | Carte de chaîne, horloge, liste « Mes chaînes » avec cadenas administrateur, confirmation centrée « Continuer la TV » |
| Code PIN | Pavé centré, sans bouton Annuler (Retour efface puis ferme), délai après 5 erreurs rappelé |
| Réglages | Catégories à gauche (Lecture, Playlists, Mode d'affichage, Contrôle parental, Récepteur, Diagnostic, Langue, À propos) |
| Diagnostic vidéo | Huit tuiles mises à jour chaque seconde, aucune valeur inventée (« non communiqué » quand le navigateur ou le téléviseur ne la donne pas) |
| Expiration (hors store) | Carte avec cadenas, « Vérifier ma licence », support facultatif, identifiant de l'appareil ; arabe de droite à gauche |

Mesures du parcours 4.1.0 (navigateur) : import Xtream 230 ms (1 208 chaînes, 300 films, 40 séries) ; zapping 73 à 261 ms ;
touches médiane 2 ms, 95 % sous 15 ms ; démarrage avec catalogue en cache 50 à 56 ms. Processeur ralenti 6 fois :
démarrage 162 ms, touches sous 15 ms, premier zapping 1 002 ms puis 114 et 122 ms. Une seule connexion à la fois chez le
fournisseur pendant tout le parcours, coupures comprises.

Mise en page TV en direct (720p, 1080p, 4K identiques) : menu 15 %, bouquets 24,1 %, chaînes 29,5 %, aperçu 31,4 %,
aperçu 16:9, vidéo calée au pixel, libellés sur une ligne, alignement 0 px, plus petit texte 15,3 / 23 / 46 px.

## 1 ter. Correctif 4.0.1 : écran TV en direct (retour de recette du 27/12 à 19:10)

Contrôle automatique `tests/e2e/layout.mjs`, rejoué à 1280×720, 1920×1080 et 3840×2160, avec des libellés volontairement longs
(nom de chaîne, bouquet, titre et résumé du programme). Toujours dans un navigateur, pas sur un téléviseur.

| Contrôle | 720p | 1080p | 4K |
|---|---|---|---|
| Menu / bouquets / chaînes / aperçu (demandé 15 / 23 / 30 / 32 %) | 15 / 23,4 / 29,6 / 31,9 % | 15 / 23,4 / 29,7 / 31,9 % | 15 / 23,4 / 29,7 / 31,9 % |
| Aperçu vidéo | 16:9 (1,778) | 16:9 (1,778) | 16:9 (1,778) |
| Vidéo calée au pixel près sur le cadre d'aperçu | oui | oui | oui |
| Libellés sur une ligne, rien ne déborde des colonnes | oui | oui | oui |
| Numéros, logos et noms alignés (écart) | 0 px | 0 px | 0 px |
| Nom, titre du programme, « Suivant » sur une ligne ; résumé ≤ 2 lignes | oui | oui | oui |
| Rubrique active distincte de l'élément au focus | oui | oui | oui |
| Plus petit texte à l'écran | 15 px | 23 px | 46 px |
| Mode Simplifié (sans menu) : rapport 23:30:32 et aperçu 16:9 | oui | oui | oui |

Autres changements : menu ramené à 15 % (144 px de maquette au lieu de 176), lignes plus basses (chaînes 32 au lieu de 38,
bouquets 30 au lieu de 34), logo toujours présent (initiales si la playlist n'en donne pas), séparateurs fins entre colonnes,
largeurs minimales par colonne (150 / 200 / 230), mise à l'échelle par le côté le plus contraignant de l'écran.
Correction associée : la propriété CSS `inset`, ignorée par les téléviseurs 2020-2021 (Chromium 68 à 79), est remplacée
partout (fenêtres, fiches, affiches, message de l'aperçu).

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

40 captures de parcours et 12 captures de mise en page (720p, 1080p, 4K), toutes marquées « Capture : navigateur Chromium sans écran, simulation 1920×1080 – pas un téléviseur ».
Elles couvrent chaque écran des trois modes, les réglages, le diagnostic, la reconnexion, l'erreur de flux et l'écran d'expiration (français et arabe).

## 5. Paquets livrés

| Fichier | SHA-256 |
|---|---|
| ma.laplateforme.tvplayerone_4.1.0_all.ipk | e1494b5b4f161bdd0c8f988ca1a60d2d2f50aa1543e973cedca6d28b8c7a4991 |
| ma.laplateforme.tvplayerone.direct_4.1.0_all.ipk | b55f5483cf88eb1bacb5842e1a392e9d9a64c267c3633a65c4e5c8608157a72b |
| TVPlayerOne-4.1.0-store-NON-SIGNE.wgt | 93baa64022e61267473f2b66e96a47066699575f62cdb86f0a05d9f9d75233a5 |
| TVPlayerOne-4.1.0-hors-store-NON-SIGNE.wgt | b5026c82a2135d3a971dd10d426fdb69fa8c438c4c82ad0e020fe3fec755398c |

Les IPK LG s'installent tels quels en mode développeur (LG signe lui-même à la publication). Les WGT Samsung doivent être
signés avec votre certificat Samsung (votre identité et l'identifiant DUID de chaque téléviseur) : `tools/sign-tizen.sh`.

## 6. Ce qui reste à tester sur de vrais téléviseurs

1. Lecture AVPlay (Samsung) et lecteur natif LG : direct TS, direct HLS, films MP4/MKV, HEVC, 4K.
2. Zapping réel, reconnexion, stabilité sur 2 h.
3. Pistes audio, sous-titres, piste DTS seule.
4. Télécommande classique, Samsung Smart Remote, LG Magic Remote (pointeur et molette).
5. Démarrage à froid et mémoire sur un modèle 2020 d'entrée de gamme.
6. Libellés de qualité et diagnostic sur un écran 4K et un écran Full HD.
7. Écran TV en direct à distance de canapé : lisibilité, répartition des colonnes et aperçu 16:9 sur l'écran réel.
7. Économiseur d'écran coupé pendant la vidéo (Samsung).
8. Configuration par QR code et portail : dépend de l'ouverture du portail tvplayerone.laplateforme.ma.
