# TVPlayer One TV 4.0.0 : matrice de compatibilité Samsung (Tizen) et LG (webOS)

État au 27/12/2026. **Aucune ligne de ce document n'a encore été vérifiée sur un vrai téléviseur.**
Les capacités viennent des fiches officielles Samsung Developers et LG webOS TV Developer
(détail et liens dans `recherche-compatibilite.md`). La colonne « Statut » sera remplie pendant la recette.

Légende du statut : **À tester** (rien de mesuré) · **OK** · **Partiel** · **KO**.
TVPlayer One ne promet aucune compatibilité universelle : chaque cellule « À tester » reste une hypothèse.

## 1. Téléviseurs visés

| Année | Samsung | Moteur web | LG | Moteur web | Visé par la 4.0.0 |
|---|---|---|---|---|---|
| 2020 | Tizen 5.5 | Chromium 69 | webOS 5.0 | Chromium 68 | **Oui (minimum garanti par le code)** |
| 2021 | Tizen 6.0 | Chromium 76 | webOS 6.0 | Chromium 79 | Oui |
| 2022 | Tizen 6.5 | Chromium 85 | webOS 22 | Chromium 87 | Oui |
| 2023 | Tizen 7.0 | Chromium 94 | webOS 23 | Chromium 94 | Oui |
| 2024 | Tizen 8.0 | Chromium 108 | webOS 24 | Chromium 108 | Oui |
| 2025 | Tizen 9.0 | Chromium 120 | webOS 25 | Chromium 120 | Oui |
| 2026 | Tizen 10 | Chromium 130 | webOS 26 | Chromium 132 | Oui |
| 2018–2019 | Tizen 4.0 / 5.0 | Chromium 56 / 63 | webOS 4.0 / 4.5 | Chromium 53 | Code compilé pour Chromium 53, **non garanti** (manifeste Samsung fixé à Tizen 5.5) |

Le code est compilé pour le moteur le plus ancien (Chromium 53) et compense l'absence de `gap` en flexbox
des moteurs 2020–2021. L'ouverture aux modèles 2018–2019 se décidera après un test réel.

## 2. Moteur de lecture utilisé par l'appli

| | Samsung | LG |
|---|---|---|
| Lecteur | AVPlay natif (décodage matériel, plan vidéo sous l'interface) | Balise `<video>` native du téléviseur |
| HLS `.m3u8` | AVPlay natif | Natif ; hls.js en secours si le natif échoue |
| MPEG-TS direct (`.ts`) | AVPlay natif | mpegts.js (MSE) ; natif en secours |
| MP4 / MKV en HTTP | AVPlay natif | Natif |
| Un seul flux ouvert à la fois | Oui (aperçu et plein écran partagent le flux) | Oui (une seule balise vidéo, exigence LG) |

## 3. Protocoles

| Protocole | Samsung | LG | Comportement de l'appli | Statut Samsung | Statut LG |
|---|---|---|---|---|---|
| HLS en direct | Oui (v7, v10 dès 2024) | Oui (v7 dès 2020) | Lecture | À tester | À tester |
| HLS en VOD | Oui | Oui | Lecture, reprise | À tester | À tester |
| MPEG-TS continu en HTTP | Oui (usage courant) | Conteneur listé ; figeages signalés sur webOS 26 | Lecture (mpegts.js sur LG) | À tester | **À tester en priorité** |
| MP4 / MKV en HTTP progressif | Oui | Oui | Lecture, avance rapide, reprise | À tester | À tester |
| MPEG-DASH | Oui | Non documenté | Lecture tentée | À tester | À tester |
| UDP, RTP, RTSP, RTMP | Non | Non documenté | **Message « Ce type de lien n'est pas lisible sur ce téléviseur »**, pas de tentative | — | — |

## 4. Codecs vidéo

| Codec | Samsung | LG | Statut Samsung | Statut LG |
|---|---|---|---|---|
| H.264 | Toutes années, jusqu'à 4K60 sur UHD | Toutes années, 1080p60 ; 4K30 ou 4K60 selon modèle | À tester | À tester |
| HEVC (H.265) | Toutes années (MKV, MP4, TS) | Toutes années, 4K60 sur UHD | À tester | À tester |
| VP9 | 2020 : sauf gamme BASIC2 | Dès 2020, jusqu'à 4K60 | À tester | À tester |
| AV1 | Dès 2020, sauf gamme FHD d'entrée | Dès 2020 | À tester | À tester |
| HDR10 / HLG | Selon dalle | Selon dalle | À tester | À tester |

## 5. Codecs audio

| Codec | Samsung | LG | Comportement de l'appli |
|---|---|---|---|
| AAC, HE-AAC, MP3 | Oui | Oui | Lecture |
| AC-3, E-AC-3 | Oui | Oui | Lecture |
| DTS | **Non depuis 2018** | Selon modèle et année | Un film avec une seule piste DTS peut rester muet : à vérifier, le message reste à confirmer sur téléviseur |

## 6. Fonctions par plateforme

| Fonction | Samsung | LG | Statut |
|---|---|---|---|
| Choix de la piste audio | AVPlay `setSelectTrack` | `audioTracks` / hls.js | À tester |
| Sous-titres intégrés | AVPlay `TEXT` | `textTracks` / hls.js | À tester |
| Sous-titres SRT externes | Non pris en charge par la 4.0.0 | Non pris en charge par la 4.0.0 | Prévu après la recette |
| Mise à l'échelle 4K, netteté, désentrelacement | Processeur d'image du téléviseur (AVPlay, mode 4K activé si l'écran est 4K) | Processeur d'image du téléviseur | À constater |
| Identifiant de l'appareil | Identifiant aléatoire TVPlayer One | Identifiant aléatoire TVPlayer One | Testé navigateur |
| Télécommande classique | Oui | Oui | À tester |
| Samsung Smart Remote (micro, pavé) | Flèches, OK, Retour, CH+/CH−, chiffres, couleurs | — | À tester |
| LG Magic Remote (pointeur, molette) | — | Pointeur et molette pris en charge | À tester |
| Démarrage automatique du téléviseur sur l'appli | Non disponible pour une appli de store | Non disponible pour une appli de store | Affiché « Non disponible » |
| Touche Retour sur l'accueil | Fenêtre de sortie | Fenêtre de sortie | Testé navigateur |

## 7. Grille de recette (flux de test fournis avec le code)

Les flux de test sont des mires générées localement (`tests/fixtures/make-media.sh`), sans contenu tiers.
À lire sur chaque téléviseur depuis un ordinateur du même réseau (`HOST=0.0.0.0 node tests/fixtures/server.mjs`).

| Flux | Format | Ce qu'on vérifie | Samsung 2020 | Samsung récent | LG 2020 | LG récent |
|---|---|---|---|---|---|---|
| sd576 | TS, H.264 1024×576 25 i/s | Badge « SD », mise à l'échelle | | | | |
| hd720 | TS, H.264 720p 25 i/s | Badge « HD » | | | | |
| fhd1080p50 | TS, H.264 1080p 50 i/s | Fluidité 50 i/s, badge « Full HD » | | | | |
| fhd1080i | TS, H.264 1080i entrelacé | Désentrelacement, pas de peigne | | | | |
| uhd2160 | TS, H.264 2160p | Badge « 4K » seulement sur écran 4K | | | | |
| film.mp4 | MP4 1080p 60 s | Avance rapide, reprise | | | | |
| Coupure serveur | Chaîne 7 du serveur de test | Reconnexion automatique | | | | |
| Chaîne hors service | Chaîne 8 du serveur de test | Message clair, pas d'écran noir | | | | |
| Lien `udp://` | Playlist M3U | Message « non lisible » | | | | |

À compléter avec ses vrais flux IPTV : un direct TS, un direct HLS, un film MKV HEVC avec AC-3, un film avec piste DTS.
