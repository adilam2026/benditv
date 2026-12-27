# Contrat appareil ↔ portail TVPlayer One (proposition v1)

Portail unique : `https://tvplayerone.laplateforme.ma`, API sous `/api/v1`. Commun à Android (variantes Play et directe), Samsung Tizen et LG webOS. Aucune base ni backend supplémentaire : ces routes s'ajoutent au backend écrit par le chantier Android.

## Principes
- L'appareil génère un identifiant d'installation aléatoire (`installId`, 32 caractères hexadécimaux), affiché « 1A2B-3C4D-5E6F ». Pas de MAC, DUID ni numéro de série.
- À l'enregistrement, le portail remet un `deviceToken` (secret propre à l'appareil, stocké chiffré sur l'appareil). Toutes les routes suivantes exigent `Authorization: Bearer <deviceToken>`.
- Le QR porte un jeton aléatoire à usage unique et de courte durée, jamais un mot de passe de serveur.
- Le code à 4 chiffres seul ne donne aucun accès permanent : le propriétaire doit être connecté à son compte ; essais limités, expiration courte.
- Les flux vidéo ne passent jamais par le portail. Les identifiants de playlist transitent uniquement en HTTPS dans la réponse `config`, jamais dans une URL, un QR ou un journal.

## Routes appareil
| Méthode | Route | Corps / réponse |
|---|---|---|
| POST | `/devices/register` | `{installId, platform: "android"\|"tizen"\|"webos", variant: "play"\|"direct"\|"samsung"\|"lg", appVersion, model, osVersion, screen, video?: {display, maxQuality, hdr, hwDecoders}}` → `201 {deviceToken}` (appel idempotent par `installId` ; un second appel ne renvoie un nouveau jeton qu'après révocation) |
| POST | `/devices/pairing` | `{}` → `200 {code: "4821", qrUrl: "https://tvplayerone.laplateforme.ma/appareils/associer#t=…", expiresAt}` (durée proposée 10 min) |
| GET | `/devices/config` | `If-None-Match` → `304` si rien n'a changé, sinon `200` + `ETag` et `{version, paired: bool, owner: {label}, sources: [{op: "add"\|"update"\|"remove", id, type: "m3u"\|"xtream"\|"stalker", name, url, user, pass, mac, epgUrl}], settings: {mode?, receiver?: {favorites?, protect?}}, pinReset?: bool, license?: {status, expiresAt}}` |
| POST | `/devices/config/ack` | `{version, status: "received"\|"applied"\|"error", message?}` → `204` |

Fréquence : à l'ouverture de l'application, toutes les 15 minutes, et toutes les 5 secondes tant que l'écran d'association est ouvert.

## Ce que le portail doit afficher
- Pour chaque appareil : plateforme (Android / Samsung / LG), variante, version de l'application, modèle, version du système, date du dernier contact, état de la dernière configuration (envoyée / reçue / appliquée / erreur).
- `pinReset` permet au propriétaire authentifié d'effacer le PIN d'un appareil à distance (récupération sans PIN universel).

## Variante Store (Samsung, LG, Google Play)
`license` n'est jamais utilisé par les versions Store pour afficher un prix ou un lien d'achat ; seules l'expiration de la playlist et l'état d'association sont montrés.

## Précisions du chantier Android (27/12, adoptées)

1. `variant` vaut `"play"` ou `"direct"` pour Android, `"samsung"` ou `"lg"` pour les téléviseurs. Le champ `license` est toujours absent des réponses aux variantes Store (`play`, `samsung`, `lg`).
2. Le code à 4 chiffres accepte au plus 5 essais par appareil ; ensuite il est bloqué jusqu'à son expiration.
3. `register` accepte un champ facultatif `video` repris de la rubrique « Cet appareil » du diagnostic Ultra Quality (écran, qualité maximale, HDR de l'écran, décodeurs matériels). Le portail l'affiche dans la fiche de l'appareil. Aucune donnée de lecture (chaîne, flux, adresse) n'y figure.

Ce fichier reste la référence commune ; le chantier Android le complétera ici quand le backend existera.

## Écran d'expiration paramétrable (demande d'Adil, 27/12 13:30, adopté par le chantier Android)

Ne concerne que les variantes sous licence (`direct` aujourd'hui ; Samsung et LG seulement si Adil décide d'une version hors store). Les variantes Store ne reçoivent jamais `license` ni `expiryScreen`.

### Dans `GET /devices/config`
```
license: { status: "active"|"trial"|"expired", expiresAt }
expiryScreen: {
  version,                                   // entier, augmente à chaque publication
  texts: { fr: {title, message, check, link, support}, en: {…}, ar: {…} },
  showLink: bool, url: "https://…",          // url ignorée si showLink est faux
  support: { phone, email, hours }
}
```
- `check` est le libellé du bouton « Vérifier ma licence », `link` celui du bouton qui ouvre `url`.
- Langue : celle de l'appareil si présente, sinon `fr`, puis le texte par défaut intégré à l'application.
- Seuls ces éléments d'affichage prédéfinis sont paramétrables : pas de HTML, pas de script, pas de mise en page envoyée par le serveur. Texte brut, longueurs maximales : titre 60, message 400, libellés 30.

### Route supplémentaire
| POST | `/devices/license/check` | `{}` → `200 {license}` ; l'appareil se débloque immédiatement si `status` n'est plus `expired`. Limité à 10 appels par heure et par appareil. |

### Règles côté appareil
- Lien : accepté seulement en `https` sur `laplateforme.ma` ou un sous-domaine (`*.laplateforme.ma`), sans identifiant ni mot de passe dans l'adresse. Tout autre lien est ignoré et le bouton masqué.
- Dernier écran reçu conservé sur l'appareil ; si le portail ne répond pas, l'appareil affiche ce dernier écran, ou à défaut le texte par défaut intégré.
- L'écran est relu à chaque ouverture (requête `config` avec `If-None-Match`).
- Expiré : navigation et lecture bloquées, rien n'est effacé (playlists, serveurs, favoris, réglages, historique). Les Réglages avancés restent accessibles pour la gestion des données et l'assistance.

### Côté portail (chantier Android)
Rubrique « Écran d'expiration » par plateforme et canal (`direct`, éventuellement `samsung`/`lg` hors store), aperçu avant publication, historique des versions avec restauration, liste blanche des domaines autorisés vérifiée aussi côté serveur.
