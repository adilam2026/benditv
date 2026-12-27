# TVPlayer One Ultra Quality sur Samsung et LG (4.0.0)

Ultra Quality est **toujours actif**, sans mode ni réglage. Il suit les mêmes règles que la version Android.
Ce document dit ce qui est fait, ce qui reste à mesurer sur de vrais téléviseurs, et ce qui n'est pas faisable.

## 1. Ce qui est en place

### Image
| Point | Samsung | LG |
|---|---|---|
| Meilleure résolution du serveur | AVPlay démarre au débit le plus haut (ou à 80 % du dernier débit mesuré) | hls.js démarre au débit estimé, sans plafonner à la taille de la fenêtre |
| Mode 4K | `SET_MODE_4K` activé seulement si l'écran est 4K | Plafond 3840×2160 seulement si l'écran est 4K |
| Mise à l'échelle, netteté, réduction de bruit, désentrelacement | Faits par le processeur d'image du téléviseur, sur le plan vidéo natif | Idem |
| Couleurs et format d'origine | Affichage « letterbox » : aucune déformation ni recadrage | `object-fit: contain` |
| HDR | Laissé au téléviseur quand le flux et l'écran le prennent en charge | Idem |
| Anciens appareils | Plafond Full HD si moins de 1,5 Go de mémoire ou modèle antérieur à 2018 : on ne dégrade jamais l'existant |

Le choix de **ne pas traiter l'image dans l'appli** est volontaire : sur ces téléviseurs, la vidéo passe par
un plan matériel séparé de l'interface. Le processeur d'image du téléviseur (Samsung Neo Quantum, LG α)
est bien plus puissant que tout ce qu'une appli web peut faire, et c'est lui qui agrandit, affine et désentrelace.

### Direct et zapping
- Un seul flux ouvert : l'aperçu et le plein écran partagent la même connexion (limite des fournisseurs respectée).
- Tampon intelligent : 2 s au départ, puis 4, 6 et 8 s si le flux coupe plusieurs fois dans la minute.
- La qualité ne monte qu'après 5 s de lecture stable, pour éviter les va-et-vient.
- **Reconnexion automatique** : 4 essais (0,8 / 1,6 / 2,4 / 3,2 s), puis un message clair au lieu d'un écran noir.
- Liens `udp`, `rtp`, `rtsp`, `rtmp` : message immédiat « non lisible sur ce téléviseur », sans attente.

### Libellés de qualité (règle commune Android / Samsung / LG)
- **SD** < 700 lignes, **HD** ≥ 700, **Full HD** ≥ 1000, **4K Native** ≥ 2000 lignes réelles du flux.
- **4K Upscaled** : flux HD ou Full HD agrandi par un écran 4K. Toujours affiché à côté de la vraie résolution
  (« Full HD · 4K Upscaled »), **jamais seul** : un flux Full HD n'est jamais présenté comme du vrai 4K.
- **HDR** : seulement si le flux annonce du HDR10 ou du HLG et que l'écran le prend en charge.
- Les noms donnés par le serveur (« FHD », « 4K » dans le titre d'une chaîne) ne sont pas utilisés.

### Diagnostic vidéo (Réglages avancés)
Moteur, résolution du flux, résolution d'affichage, mise à l'échelle, débit, images par seconde, codec,
décodage, images perdues, interruptions (nombre et durée), et la section « Cet appareil ».
Remis à zéro à chaque zapping. Rien n'est envoyé hors du téléviseur, aucune adresse de flux n'est affichée.
Un encadré facultatif peut s'afficher en haut à droite pendant la lecture (désactivé par défaut).

## 2. Mesures déjà faites (navigateur, pas un téléviseur)

Navigateur Chromium sans écran, flux de test locaux. Ce ne sont **pas** des mesures sur téléviseur.
- Zapping jusqu'à la première image : 101 à 331 ms ; 180 à 207 ms avec un processeur ralenti 6 fois.
- Coupure du serveur sur une chaîne : 2 interruptions comptées, la lecture reprend seule.
- Chaîne hors service : message clair après les 4 essais, pas d'écran noir.
- Une seule connexion ouverte au fournisseur pendant tout le parcours.

Il n'existe pas de version « avant » sur Samsung et LG : c'est la première. Les mesures avant/après se feront
donc contre les autres lecteurs du téléviseur (point 4).

## 3. Agrandissement par IA ou par le processeur graphique : étude

**Conclusion : pas faisable en production sur ces téléviseurs, désactivé.**
- La vidéo AVPlay (Samsung) et la vidéo native LG s'affichent sur un plan matériel que l'appli ne peut pas lire :
  impossible d'en récupérer les images pour les retraiter.
- Pour retraiter, il faudrait décoder en JavaScript ou via MSE puis redessiner chaque image en WebGL :
  on perdrait le décodage matériel, le HDR et le processeur d'image du téléviseur, pour un résultat moins bon
  et une forte charge sur des puces modestes (risque de saccades et de dépassement mémoire : 300 à 380 Mo maximum chez Samsung).
- WebGPU et les accélérateurs d'IA ne sont pas ouverts aux applis web sur Tizen ni sur webOS.
- Les téléviseurs récents font déjà leur propre agrandissement par IA (Samsung « AI Upscaling », LG « AI Picture »),
  activable dans les réglages image du téléviseur. C'est la vraie voie pour ces appareils.

## 4. Comparaison avec les autres lecteurs (à faire sur téléviseur)

VLC et Kodi n'existent pas sur Samsung Tizen ni LG webOS. La comparaison se fera donc, **dans les mêmes conditions**,
contre le lecteur multimédia intégré du téléviseur et un ou deux lecteurs IPTV du store installés sur le même modèle :
- même téléviseur, même réseau, même playlist, mêmes chaînes, à la même heure ;
- 20 zappings chronométrés (vidéo filmée au téléphone à 60 i/s) ;
- 30 min sur une chaîne sport 50 i/s : saccades, décalage son/image, interruptions ;
- un film 4K et un Full HD : netteté, couleurs, libellé affiché ;
- coupure volontaire du Wi-Fi 10 s : reprise ou non, temps de reprise ;
- mémoire : moniteur de ressources Samsung (mode développeur) ou `ares-inspect` chez LG.
Le résultat ira dans `rapport-tests.md`, avec photos et vidéos.
