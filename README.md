# ZapTV — lecteur IPTV pour Mi Box et téléphone Android

Lecteur de télévision en direct (V1 : direct uniquement, sans VOD, séries ni enregistrement), conçu pour un zapping rapide à la télécommande. Un seul APK pour Android TV et téléphone.

- **Android minimal : 6.0 (API 23).** Toutes les Mi Box internationales (Mi Box, Mi Box S, Mi Box 4K, Mi TV Stick) sont compatibles. Les Mi Box 3/3C du marché chinois (Android 4.4/5) ne le sont pas.
- Kotlin, Media3/ExoPlayer 1.5.1 (décodage matériel), Room, DataStore, OkHttp.
- Aucun compte, aucun serveur intermédiaire, aucune télémétrie. Aucune chaîne préchargée.

## Installer l'APK

L'APK se trouve dans l'onglet **Actions** du dépôt GitHub → dernière exécution réussie → artefact `zaptv-apk` (fichier zip contenant `app-debug.apk`, ou `app-release.apk` si la signature est configurée).

**Mi Box (au choix)**

1. *Clé USB* : copiez l'APK sur une clé, branchez-la, ouvrez-la avec un gestionnaire de fichiers (ex. « File Commander », « X-plore ») puis installez.
2. *Application « Downloader »* (Play Store de la Mi Box) : saisissez l'URL de téléchargement de l'APK.
3. *ADB* depuis un PC du même réseau :
   - Paramètres → Préférences de l'appareil → À propos → appuyez 7 fois sur « Build » ;
   - Préférences de l'appareil → Options pour les développeurs → activez « Débogage USB » ;
   - `adb connect IP_DE_LA_MIBOX:5555` puis `adb install -r app-debug.apk`.

À la première installation, autorisez les « sources inconnues » pour l'application utilisée (Android 8 et plus : autorisation par application ; Android 6/7 : réglage global dans Sécurité). ZapTV apparaît ensuite dans la rangée d'applications avec sa bannière.

**Téléphone** : téléchargez l'APK, ouvrez-le, autorisez l'installation depuis cette source.

> La version de test s'installe sous l'identifiant `ma.laplateforme.benditv.test`. Chaque compilation GitHub sans signature permanente utilise une clé différente : pour la mettre à jour, désinstallez d'abord l'ancienne version (les sources sont à ressaisir). Configurez la signature permanente (plus bas) pour des mises à jour sans perte.

## Ajouter une source

Réglages → Sources → **Ajouter une source**, puis :

- **Playlist M3U / M3U8 par URL** : collez l'adresse. Si l'URL est directement un flux HLS, elle est ajoutée comme chaîne unique.
- **Xtream Codes** : adresse du serveur (`http://exemple.com:8080`), identifiant, mot de passe. Le guide TV du serveur est utilisé automatiquement.
- **Fichier M3U** : via le sélecteur de fichiers Android, si l'appareil en possède un. Sur Mi Box, préférez l'URL.
- **Guide XMLTV** (facultatif) : URL `.xml` ou `.xml.gz`. Sinon, le guide annoncé par la playlist (`url-tvg`) est utilisé.

**Tester** vérifie la source sans l'enregistrer. **Enregistrer** importe le catalogue et affiche le nombre de chaînes et de lignes ignorées. Une source en HTTP est signalée : identifiants et adresse circulent alors en clair.

Une actualisation qui échoue conserve le dernier catalogue valide et les favoris. Le catalogue est actualisé en arrière-plan après 12 h, et le guide après 6 h.

## Utilisation à la télécommande

| Écran | Touche | Action |
|---|---|---|
| Accueil | ▲▼ | Catégories (Reprendre, Favoris, Toutes, groupes) ; la liste suit le focus |
| Accueil | OK sur « Reprendre » | Relance la dernière chaîne |
| Liste | OK / OK maintenu | Regarder / ajouter ou retirer des favoris |
| Liste | ◀ | Retour aux catégories |
| Lecture | ▲ / ▼ (ou CH+/CH−) | Chaîne précédente / suivante de la liste active (favoris compris) |
| Lecture | OK | Commandes : favori, format d'image, audio, sous-titres |
| Lecture | Retour | Ferme le bandeau, puis revient à la liste, focus sur la chaîne regardée |

Option : Réglages → « Ouvrir directement la dernière chaîne au démarrage ».

Profils de lecture (Réglages) : **Rapide** (par défaut, lecture dès 0,5 s de tampon) ou **Stable** (2,5 s de tampon, 20 à 50 s de réserve, plus de tentatives : pour un Wi-Fi irrégulier). Le détail figure dans `player/PlaybackProfile.kt`.

## Mesurer le zapping

Réglages → **Diagnostic** affiche, pour la session : délai sélection → première image rendue (horloge monotone, événement de première image d'ExoPlayer), dernier zapping, médianes séparées pour les flux locaux et distants, nombre de mesures, pressions annulées (exclues de la médiane), échecs, remises en mémoire tampon, résolution, codec, décodeur, débit et profil.

**Résultat Mi Box : À mesurer sur Mi Box.** Aucune mesure sur appareil physique n'a été faite à ce jour.

Procédure :

1. **Flux locaux contrôlés** : sur un PC du même réseau (ffmpeg et python3 requis), lancez `./tools/flux_locaux.sh IP_DU_PC`. Ajoutez la source `http://IP_DU_PC:8000/locaux.m3u`.
2. Mi Box reliée en Ethernet ou en Wi-Fi 5 GHz stable, profil **Rapide**. Diagnostic → « Réinitialiser les mesures ».
3. Lancez « Locale 1 », attendez l'image, puis faites **20 zappings** avec ▼, en attendant l'image à chaque fois (environ 3 s entre deux pressions).
4. Relevez dans Diagnostic la médiane « flux locaux », le nombre de mesures et d'échecs. Recommencez avec le profil **Stable**.
5. **Flux distants** : même procédure sur votre source réelle, médiane « flux distants ».
6. Pour chaque résultat, notez : modèle de Mi Box et version Android, profil, type de flux (HLS ou MPEG-TS, résolution, codec affichés), réseau (Ethernet, Wi-Fi 2,4/5 GHz) et serveur.

Objectif de travail : médiane inférieure à 2 s sur les flux locaux de référence. Sur les flux distants, le résultat dépend surtout du serveur et de l'encodage (intervalle entre images clés).

Test de charge : `python3 tools/generer_playlist_test.py 10000 > tools/out/10000.m3u`, servez le dossier (`python3 -m http.server 8000 --directory tools/out`) et ajoutez l'URL dans ZapTV.

## Compiler

- **GitHub Actions** (`.github/workflows/android.yml`) : à chaque push, exécute les tests unitaires, compile l'APK et le conserve 30 jours comme artefact. Aucun secret n'est publié.
- **En local** : JDK 17 et SDK Android (API 35), puis `./gradlew assembleDebug`. L'APK se trouve dans `app/build/outputs/apk/debug/`.

## Signature permanente (mises à jour sans désinstaller)

```bash
keytool -genkeypair -v -keystore zaptv-release.jks -alias zaptv -keyalg RSA -keysize 4096 -validity 10000
```

Conservez ce fichier et ses mots de passe en lieu sûr : sans eux, aucune mise à jour n'est possible.

- **Local** : créez `keystore.properties` (déjà ignoré par git) avec `storeFile=/chemin/zaptv-release.jks`, `storePassword=…`, `keyAlias=zaptv`, `keyPassword=…`, puis `./gradlew assembleRelease`.
- **GitHub** : Settings → Secrets and variables → Actions, ajoutez `ZAPTV_KEYSTORE_BASE64` (sortie de `base64 -w0 zaptv-release.jks`), `ZAPTV_KEYSTORE_PASSWORD`, `ZAPTV_KEY_ALIAS` et `ZAPTV_KEY_PASSWORD`. Le workflow produit alors aussi `app-release.apk`.

## Confidentialité

- Identifiants, URL de playlists, de guide et de flux sont chiffrés en base (AES-GCM, clé protégée par Android Keystore).
- Les journaux, le diagnostic et les messages d'erreur masquent toute URL et tout identifiant.
- Sauvegarde Android désactivée. Validation normale des certificats HTTPS (aucun contournement).

## Limites connues de la V1

- Direct uniquement (pas de VOD, séries, replay, enregistrement).
- La lecture s'arrête quand on quitte l'application ; elle reprend au retour.
- Flux RTMP, RTSP, UDP et multicast non pris en charge (lignes ignorées et comptées à l'import).
- Playlists supposées en UTF-8 ; les caractères d'un fichier en Latin-1 peuvent s'afficher mal.
