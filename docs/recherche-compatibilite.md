# TVPlayer One TV : matrice de compatibilité Samsung (Tizen) et LG (webOS)

Recherche documentaire du 27/12/2026. Rien ici n'a encore été testé sur un vrai téléviseur.

**Légende**
- **[OFF]** : lu sur la documentation officielle Samsung Developers ou LG webOS TV Developer (lien en fin de document).
- **[DÉD]** : déduit d'une donnée officielle, par exemple les capacités JavaScript déduites de la version de Chromium.
- **[COM]** : source communautaire (forum, presse, projet open source). Non garanti.
- **[À VÉRIFIER]** : à confirmer sur un téléviseur réel avant de promettre quoi que ce soit.

TVPlayer One ne fournit aucun contenu : il lit les sources de l'utilisateur (M3U, Xtream Codes, portail Stalker/MAC). Les flux IPTV « du monde réel » sont souvent du **MPEG-TS brut en HTTP** (`.ts` en direct) ou du **HLS** (`.m3u8`). Pour les films et séries, ce sont plutôt des fichiers **MP4/MKV en HTTP progressif**. C'est surtout sur ces trois cas que les tests réels doivent porter.

---

## 1. Version du moteur web et niveau JavaScript, par année

| Année | Samsung Tizen | Moteur Samsung [OFF] | LG webOS | Moteur LG [OFF] | async/await et ES2017 [DÉD] |
|---|---|---|---|---|---|
| 2017 | Tizen 3.0 | Chromium M47 | webOS 3.5 | Chromium 38 | Non (ES2015 partiel) |
| 2018 | Tizen 4.0 | M56 | webOS 4.0 | Chromium 53 | Samsung oui (≥ M55) ; **LG non** |
| 2019 | Tizen 5.0 | M63 | webOS 4.5 | Chromium 53 | Samsung oui ; **LG non** |
| 2020 | Tizen 5.5 | M69 | webOS 5.0 | Chromium 68 | Oui (ES2017 ; ES2018 partiel) |
| 2021 | Tizen 6.0 | M76 | webOS 6.0 | Chromium 79 | Oui |
| 2022 | Tizen 6.5 | M85 | webOS 22 | Chromium 87 | Oui |
| 2023 | Tizen 7.0 | M94 | webOS 23 | Chromium 94 | Oui |
| 2024 | Tizen 8.0 | M108 | webOS 24 | Chromium 108 | Oui |
| 2025 | Tizen 9.0 | Chromium M120 | webOS 25 | Chromium 120 | Oui |
| 2026 | Tizen 10.0 | Chromium M130 | webOS 26 | Chromium 132 | Oui |

À retenir :
- **Cible de compilation** : pour couvrir 2018–2019 chez LG (Chromium 53), il faut **transpiler en ES5/ES2015** (par exemple avec Babel) et éviter les fonctionnalités récentes : `async/await` non transpilé, `?.`, `??`, `Object.fromEntries`, les champs de classe. Si l'on vise seulement **2020 et après**, ES2017 suffit des deux côtés (Chromium 68–69 minimum).
- Samsung précise que le tableau ES6 indique « Module objects : Yes (partially) » de 2020 à 2026 et « No » en 2018–2019 [OFF]. Il faut donc **un seul fichier JS empaqueté (bundle), sans modules ES natifs**.
- Sur les modèles Samsung de 2023 et après, le User-Agent peut changer lors des mises à jour de l'OS. Pour connaître la version, il vaut mieux lire `tizen.systeminfo` plutôt que le User-Agent [OFF].
- Applications web LG : résolution 1920×1080 (par défaut) ou 1280×720, **pas d'UHD pour l'interface** [OFF]. Samsung : interface en 1920×1080 sur tous les modèles [OFF].

## 2. Moteur de lecture : quelle voie sur chaque plateforme

| Sujet | Samsung (Tizen) | LG (webOS) |
|---|---|---|
| Lecteur recommandé | **AVPlay** (`webapis.avplay`), un lecteur natif matériel affiché sous la couche HTML | **Balise `<video>` HTML5**, branchée sur le lecteur natif du système (uMediaServer) |
| Options natives | `setStreamingProperty`, `setBufferingParam` (tampon par défaut de 10 s ou 15 Mo) [OFF] | `mediaOption` passé dans `<source type="…;mediaOption=…">` : `mediaTransportType` (URI par défaut, HLS automatique pour `.m3u8`), `transmission.playTime.start` (reprise en ms), `adaptiveStreaming` (maxWidth/maxHeight, bps.start) [OFF] |
| MSE (pour hls.js, mpegts.js) | Présent, mais **MSE limité à la FHD (pas d'UHD)** sur les fiches 2018 et 2020 [OFF] | MSE au niveau « W3C Proposed REC » sur 4.x, puis « W3C REC » à partir de 5.0 (2020) [OFF] |
| Plusieurs vidéos simultanées | Non documenté pour AVPlay [À VÉRIFIER]. Samsung conseille d'éviter plusieurs `<video>` actives [OFF] | **« Simultaneous use of two <video> tags, or <video> and <audio> tags is not officially supported on webOS TV »** [OFF] |

Conséquence pour TVPlayer One : **un seul décodeur actif à la fois**. Pas d'aperçu vidéo pendant qu'une autre vidéo tourne, ce qui rejoint la règle déjà fixée pour la limite de connexions du fournisseur. Pour le zapping rapide, on réutilise le même lecteur au lieu d'en créer un second.

## 3. Protocoles et conteneurs

| Protocole / format | Samsung AVPlay | LG `<video>` natif |
|---|---|---|
| HLS `.m3u8` | Oui. Version 7 de 2017 à 2023, **version 10 à partir de 2024** [OFF]. fMP4 accepté, CMAF depuis 2020 [OFF] | Oui. HLS v5 sur 4.x, **v7 à partir de 5.0** [OFF]. EXT-X-MEDIA (pistes séparées) non pris en charge jusqu'à 3.5 ; multi-audio et sous-titres WebVTT multiples « partiellement » pris en charge (VoD seulement pour les sous-titres) [OFF] |
| MPEG-DASH `.mpd` | Oui, toutes années [OFF] | Absent de la page officielle des protocoles. LG écrit : « Media and DRM formats that are unmentioned in this article are not supported or not recommended » [OFF]. Possible via MSE et dash.js [À VÉRIFIER] |
| Smooth Streaming | Oui (pas de recherche en direct) [OFF] | Non mentionné, donc non recommandé [OFF] |
| MP4, MKV ou TS en HTTP progressif | Conteneurs listés : MP4, MKV, TS/TP/TRP, M2TS, AVI, MOV, FLV, WebM… [OFF]. Lecture d'une URL HTTP : oui (`open()` accepte « a remote URL ») [OFF] | Conteneurs listés : MP4/M4V/MOV, MKV, TS/TRP/TP/MTS, AVI… [OFF]. Lecture HTTP/HTTPS : oui ; HTTP/2 à partir de 5.0, pas d'HTTP/3 [OFF] |
| **MPEG-TS en direct (flux `.ts` continu)** | Utilisé couramment par les lecteurs IPTV sur Tizen [COM] — **[À VÉRIFIER]** (délai de démarrage, stabilité sur plusieurs heures) | Le conteneur TS est listé, mais rien n'est dit d'un flux TS continu. Un rapport de bug d'août 2026 sur webOS 26 signale des flux TS en direct qui se figent après 1–2 s dans plusieurs applis IPTV [COM]. Alternative : **mpegts.js via MSE** [À VÉRIFIER] |
| RTMP | Seulement sur les téléviseurs 2012–2014 [OFF] | Non mentionné [OFF] |
| UDP / multicast | **« Samsung TVs do not support the UDP protocol »** (sauf hôtellerie) [OFF] | Non mentionné [OFF] |
| RTP / RTSP | RTP unicast non pris en charge sur TV [OFF]. RTSP non documenté | Non mentionné [OFF] |

Les liens `udp://` ou `rtp://` d'une playlist doivent donc être signalés à l'utilisateur comme « non lisibles sur ce téléviseur ». Il ne faut pas les proposer à la lecture.

## 4. Codecs vidéo par année

| Codec | Samsung [OFF] | LG [OFF] |
|---|---|---|
| H.264 | Toutes années. UHD 60 i/s sur les gammes UHD ; 1080p60 sur les gammes FHD | Toutes années. 1080p60 sur tous les modèles, 4K30 (4K60 sur certains) |
| HEVC (H.265) | Toutes années, **uniquement dans MKV, MP4 et TS** | Toutes années (Main/Main10). 4K60 sur les UHD, 8K sur les 8K |
| VP9 | 2018 : gammes UHD (pas la gamme FHD STANDARD3). 2020 : PREMIUM, STANDARD et BASIC1 (pas BASIC2) | 4.0 : listé dans MKV seulement. 5.0 et après : jusqu'à 4K60 |
| AV1 | 2018 : non. **2019 : [À VÉRIFIER]**. 2020 : oui, sauf la gamme d'entrée FHD BASIC2. 2024 : oui sur les gammes PREMIUM listées | 4.x : non listé. **5.0 (2020) et après : oui**, jusqu'à 4K60 (8K sur les 8K) |
| VC-1 / WMV | Listés jusqu'en 2024, **retirés sur 24TV_BASIC4 et les modèles 2025 et après** | Listés |

Point d'attention : sur Samsung, la gamme exacte d'un modèle (PREMIUM, STANDARD, BASIC…) change ce qui est pris en charge. La liste « TV Model Groups » de Samsung donne la correspondance entre gamme et références commerciales.

## 5. Codecs audio

| Codec | Samsung [OFF] | LG |
|---|---|---|
| AAC / HE-AAC | Oui | Oui (sauf le profil AAC Main) [OFF] |
| AC-3 (Dolby Digital) | Oui | Oui [OFF] |
| E-AC-3 (Dolby Digital Plus, « DD+ ») | Oui | Oui [OFF] |
| MP3 | Oui | Oui [OFF] |
| AC-4 | Oui | Certains modèles seulement [OFF] |
| **DTS** | **Non depuis 2018**. Les fiches 2018, 2020 et 2024 disent : « The DTS Audio codec is not supported on 20xx TVs » | **Contradictoire**. Les fiches LG 4.0, 5.0 et 6.0 citent DTS dans MKV, et la fiche 24 l'indique « specific models only » [OFF]. Mais la presse rapporte un retrait sur les modèles 2020, un retour en 2023 et un nouveau retrait en 2025 [COM]. **[À VÉRIFIER] modèle par modèle** |

Conséquence : un film MKV avec **une seule piste DTS** sera muet ou refusé sur Samsung, et sur une partie des LG. L'appli doit le détecter et afficher un message clair (« piste audio DTS non prise en charge par ce téléviseur ») au lieu d'un écran noir.

## 6. Pistes audio et sous-titres

| Fonction | Samsung AVPlay | LG |
|---|---|---|
| Lister les pistes | `getTotalTrackInfo()` renvoie `index`, `type` (AUDIO, TEXT…) et `extra_info` (langue) ; à appeler en état READY, PLAYING ou PAUSED [OFF] | `video.audioTracks` : pris en charge depuis webOS 3.0, d'après un membre de l'équipe LG sur le forum (mars 2025) [COM, quasi-officiel] |
| Changer de piste audio | `setSelectTrack('AUDIO', index)`, possible pendant la lecture [OFF]. En DASH, changement audio depuis Tizen 5.0 [OFF] | Mettre `enabled = true` sur la piste voulue. Un utilisateur du forum signale que le son ne changeait pas : **[À VÉRIFIER]** |
| Sous-titres intégrés au fichier | Oui, sélection par `setSelectTrack('TEXT', index)`. **« TEXT » non pris en charge en DASH** [OFF] | Non documenté pour MKV ou TS [À VÉRIFIER] |
| Sous-titres externes | Fichier **local uniquement** (« Only absolute local paths are supported ») : il faut le télécharger d'abord (API Download, racine `wgt-private-tmp`) et le déclarer avant `prepare()` [OFF]. Formats cités par le guide : SAMI `.smi` (UTF-8), SMPTE-TT, DFXP (Smooth Streaming). **SRT non cité** [À VÉRIFIER] ; WebVTT cité pour HLS et DASH [OFF] | Seul **WebVTT (.vtt)** est listé [OFF]. Pour le SRT : convertir en WebVTT dans l'appli, ou afficher le texte nous-mêmes en HTML [DÉD] |

Recommandation : prévoir **notre propre afficheur de sous-titres en HTML** (analyse du SRT ou du VTT en JavaScript, synchronisé sur `currentTime`), sur les deux plateformes. On ne dépend ainsi pas des formats acceptés par chaque modèle.

## 7. Mémoire, performances et anciens modèles

- **Samsung** : limite de **380 Mo sur les modèles UHD et 300 Mo sur les FHD** (PSS + swap + GPU + GEM), décodage vidéo compris. Ces chiffres viennent de la page « HW Resource Management » [OFF]. L'API PMS (`getWebAppMemoryUsage`, `getWebAppMemoryLimit`) n'existe qu'**à partir de Tizen 10** [OFF].
- Guide mémoire Samsung [OFF] : une image 1080p décodée coûte environ 8,3 Mo. Il faut **virtualiser les listes de plus d'environ 100 éléments** et libérer images et vidéos quand l'appli passe en arrière-plan. Une appli tuée faute de mémoire « reloads from scratch on return ».
- **Démarrage** : Samsung exige au maximum **10 s** entre le clic sur l'icône et la première page, l'idéal étant 5 s [OFF].
- **LG** : aucune limite chiffrée trouvée [À VÉRIFIER]. Le système affiche « This app will now restart to free up memory » quand la mémoire manque [COM].
- **Anciens modèles** (2018–2019, gammes FHD d'entrée) : peu de mémoire, et un moteur ancien chez LG (Chromium 53). Pour eux : pas de jaquettes en haute définition, une grille virtualisée, un catalogue chargé par pages, aucune animation lourde (`will-change` seulement pendant l'animation).
- **4K** : Samsung demande `setStreamingProperty('SET_MODE_4K', 'TRUE')` pour un flux adaptatif 4K [OFF]. LG : limiter `maxWidth`/`maxHeight` dans `mediaOption` [OFF].

## 8. Identifiant unique du téléviseur

| | Samsung | LG |
|---|---|---|
| API | `webapis.productinfo.getDuid()`, niveau de privilège **Public**, privilège `http://developer.samsung.com/privilege/productinfo` à déclarer dans config.xml [OFF] | `luna://com.webos.service.sm` → `deviceid/getIDs` avec `["LGUDID"]`, depuis webOS 3.0, pas disponible dans l'émulateur [OFF] |
| Condition | — | LG : « Before you use this API, you must get the user's agreement for using their personal information » [OFF] |

Recommandation : comme sur Android, générer **notre propre identifiant aléatoire** au premier lancement et le stocker localement. Le DUID ou le LGUDID ne servent qu'en complément, après consentement, pour ne pas dépendre d'un identifiant matériel.

## 9. Ce qu'il faut tester en priorité sur de vrais téléviseurs

1. Un flux **MPEG-TS en direct** sur HTTP : délai jusqu'à la première image, zapping, stabilité sur 2 h. Samsung AVPlay ; LG `<video>` natif **et** mpegts.js.
2. Un flux **HLS en direct**, avec et sans pistes audio séparées.
3. Des **MKV en HEVC** avec pistes AC-3, E-AC-3 et **DTS** (pour vérifier que le message d'erreur s'affiche bien).
4. Le **changement de piste audio** et les **sous-titres** (intégrés, puis SRT externe).
5. La mémoire sur un **modèle FHD d'entrée de gamme 2020** et un **LG webOS 4.x** (catalogue de 20 000 chaînes).
6. Le temps de démarrage à froid (maximum 10 s chez Samsung, cible interne 2 s avec cache).

Matériel à réunir au minimum : un Samsung 2020 FHD (Tizen 5.5), un Samsung 2023 ou plus récent, un LG 2019 (webOS 4.5), un LG 2022 ou plus récent.

---

## Sources (consultées les 26–27/12/2026)

Officielles Samsung :
- Web Engine Specifications : https://developer.samsung.com/tv/develop/specifications/web-engine-specifications
- General Specifications : https://developer.samsung.com/smarttv/develop/overview.html
- Adaptive Streaming : https://developer.samsung.com/tv/develop/guides/multimedia/adaptive-streaming
- Fiches vidéo 2018, 2020, 2024 : https://developer.samsung.com/smarttv/develop/specifications/media-specifications/2018-tv-video-specifications.html, https://developer.samsung.com/smarttv/develop/specifications/media-specifications/2020-tv-video-specifications.html, https://developer.samsung.com/smarttv/develop/specifications/media-specifications/2024-tv-video-specifications.html (la fiche 2024 n'a été lue qu'en partie, car la page est très longue ; les fiches 2019, 2021–2023, 2025 et 2026 n'ont pas été lues)
- AVPlay API : https://developer.samsung.com/tv/develop/api-references/samsung-product-api-references/avplay-api (lue en partie)
- Subtitles : https://developer.samsung.com/tv/develop/guides/multimedia/subtitles
- Multimedia Streaming Q&A : https://developer.samsung.com/smarttv/develop/faq/multimedia-streaming.html
- Specifications and Feature Support Q&A : https://developer.samsung.com/smarttv/develop/faq/specifications-and-feature-support.html
- HW Resource Management : https://developer.samsung.com/smarttv/develop/ai-tv-platform-standards/hw-resource-management.html
- Web App Memory Optimization Guide : https://developer.samsung.com/smarttv/develop/guides/web-app-memory-optimization-guide.html
- Retrieving Platform Information : https://developer.samsung.com/SmartTV/develop/guides/fundamentals/retrieving-platform-information.html
- ProductInfo API : https://developer.samsung.com/smarttv/develop/api-references/samsung-product-api-references/productinfo-api.html
- TV Model Groups (non lue en détail) : https://developer.samsung.com/smarttv/develop/specifications/tv-model-groups

Officielles LG :
- Web API and Web Engine : https://webostv.developer.lge.com/develop/specifications/web-api-and-web-engine
- Streaming Protocol and DRM : https://webostv.developer.lge.com/develop/specifications/streaming-protocol-drm
- Formats audio et vidéo 4.0, 5.0, 6.0, 24 : https://webostv.developer.lge.com/develop/specifications/video-audio-40, …-50, …-60, …-240 (les fiches 4.5, 22, 23, 25 et 26 n'ont pas été lues)
- mediaOption : https://webostv.developer.lge.com/develop/guides/mediaoption-parameter
- FAQ sur deux balises vidéo : https://webostv.developer.lge.com/faq/can-i-use-two-video-tags-at-the-same-time
- Device Unique ID : https://webostv.developer.lge.com/develop/references/device-unique-id
- appinfo.json : https://webostv.developer.lge.com/develop/references/appinfo-json

Communautaires et presse :
- Forum LG, audioTracks (réponse de l'équipe LG, 24/03/2025) : https://forum.webostv.developer.lge.com/t/video-multi-audio/24156
- Forum LG, flux IPTV figés sur webOS 26 (28/08/2026) : https://forum.webostv.developer.lge.com/t/bug-report-live-iptv-streams-freeze-after-1-2-seconds-on-webos-26/28360
- mpegts.js sur webOS (ticket 169) : https://github.com/xqq/mpegts.js/issues/169
- DTS chez LG (TechRadar, 31/03/2025) : https://www.techradar.com/televisions/lg-removes-dts-audio-from-its-2025-tvs-heres-what-that-means-in-practice
