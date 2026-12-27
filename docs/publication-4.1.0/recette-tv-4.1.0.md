# Recette TVPlayer One 4.1.0 sur vrais téléviseurs Samsung et LG

À faire par toi, sur au moins un Samsung et un LG. Compte environ 45 minutes par téléviseur.
L'installation se fait en mode développeur : voir `installation-mode-developpeur.md` (dossier docs-4.1.0).
Rien n'est soumis aux stores avant ta validation écrite, store par store.

## Paquets à installer

| Téléviseur | Paquet | Remarque |
|---|---|---|
| LG | `ma.laplateforme.tvplayerone_4.1.0_all.ipk` | Version Store |
| LG | `ma.laplateforme.tvplayerone.direct_4.1.0_all.ipk` | Version hors store (licences, écran d'expiration) |
| Samsung | `TVPlayerOne-4.1.0-store-NON-SIGNE.wgt` | À signer avec ton certificat Samsung (identité + DUID du téléviseur) avant installation |
| Samsung | `TVPlayerOne-4.1.0-hors-store-NON-SIGNE.wgt` | Idem |

Les empreintes SHA-256 sont dans `SHA256SUMS`.

## Avant de commencer

- Note le modèle exact, l'année et la version du système (Réglages du téléviseur > Assistance > À propos).
- Utilise une playlist que tu as le droit de regarder, ou le serveur de test (voir la fin du guide d'installation).
- Si ta playlist n'accepte qu'une connexion à la fois, ferme les autres lecteurs.

## Grille de test

Coche OK, KO ou « non testé ». En cas de KO, une photo de l'écran suffit.

| N° | Test | Résultat attendu | Samsung | LG |
|---|---|---|---|---|
| 1 | Premier lancement | Écran « Ajoutez votre playlist » en moins de 5 s, logo TVPlayer One (« One » en rouge) | | |
| 2 | Ajout Xtream | Formulaire au clavier de la télécommande, « Vérifier et ajouter » charge les chaînes | | |
| 3 | Ajout M3U | Lien saisi, chaînes chargées | | |
| 4 | Choix du mode | Trois cartes : Simplifié, Avancé, Récepteur | | |
| 5 | Avancé : accueil | Menu fixe à gauche (8 rubriques), contenu de ta playlist | | |
| 6 | TV en direct | Colonnes menu / bouquets / chaînes / aperçu lisibles, rien d'écrasé, noms longs coupés par « … » | | |
| 7 | Zapping | Haut/Bas et CH+/CH- changent de chaîne en moins d'une seconde environ | | |
| 8 | Numéro direct | Taper un numéro ouvre la chaîne | | |
| 9 | Bandeau et liste | Droite ou Info : bandeau ; OK : liste des chaînes ; Gauche : menu | | |
| 10 | Étiquette qualité | HD / Full HD / 4K / HDR conforme au flux réel (vérifier avec le Diagnostic) | | |
| 11 | Coupure | Débrancher puis rebrancher le réseau : message puis reprise automatique | | |
| 12 | Guide TV | Grille sur 2 heures si ta source fournit le guide | | |
| 13 | Films | Fiche, lecture, avance 30 s / retour 10 s, reprise au même endroit | | |
| 14 | Séries | Saisons, épisodes, reprise | | |
| 15 | Pistes | Choix audio et sous-titres quand le flux en a plusieurs | | |
| 16 | Favoris | Jaune ajoute ou retire, la rubrique Favoris se remplit | | |
| 17 | Recherche | Résultats dans toutes les playlists | | |
| 18 | Simplifié | Peu de rubriques, liste puis fiche, pas d'accueil chargé | | |
| 19 | Récepteur | Démarre sur la dernière chaîne en plein écran ; Gauche ouvre la fenêtre de confirmation ; actions admin protégées par le code | | |
| 20 | Contrôle parental | Code demandé pour les contenus verrouillés | | |
| 21 | Réglages > Diagnostic | Résolution du flux, de l'affichage, débit, coupures | | |
| 22 | Configurer depuis mon téléphone | QR et code affichés ; association réelle quand le portail est en ligne | | |
| 23 | Arrière-plan | Touche Accueil puis retour dans l'appli : lecture reprise | | |
| 24 | Sortie | Retour sur l'accueil : « Quitter TVPlayer One ? » | | |
| 25 | Économiseur d'écran | Aucun économiseur pendant 15 min de vidéo | | |
| 26 | Pointeur Magic Remote (LG) | Survol et clic fonctionnent, molette fait défiler | — | |
| 27 | Mise à jour | Réinstaller le même paquet par-dessus : playlists, favoris et réglages conservés | | |
| 28 | Hors store seulement | Écran d'expiration de licence tel que réglé sur le portail, données conservées | | |
| 29 | Fluidité générale | Aucun gel, aucune perte de focus, réponse immédiate aux touches | | |

## App Self Checklist LG (à recopier dans le Seller Lounge)

| Point | Tests de la grille |
|---|---|
| Lancement sans erreur, indicateur de chargement | 1 |
| Navigation complète avec les 4 flèches, OK et Retour | 5 à 19 |
| Pointeur et molette de la Magic Remote | 26 |
| Retour sur l'accueil : sortie vers le système | 24 |
| Lecture vidéo avec commandes à l'écran | 13, 14 |
| Jamais d'écran noir sans message | 11 |
| Reprise après passage en arrière-plan | 23 |
| Aucun contenu interdit fourni par l'appli | Lecteur sans contenu |
| Données de connexion protégées | Identifiants chiffrés sur le téléviseur |

## Après la recette

1. Envoie-moi la grille remplie et les photos des KO.
2. Je corrige dans une seule version, puis je mets à jour la matrice de compatibilité.
3. Tu valides, store par store. Seulement ensuite : création de la fiche et soumission, par toi.
