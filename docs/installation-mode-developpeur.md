# Installer TVPlayer One 4.1.0 sur un vrai téléviseur (mode développeur)

Cette procédure sert à la recette, sans passer par un store. Rien n'est publié.

**Il faut un ordinateur** (Windows, macOS ou Linux) branché sur le **même réseau Wi-Fi** que le téléviseur.
Samsung et LG n'offrent aucune méthode officielle depuis un téléphone ou une clé USB.

## Les paquets livrés

| Fichier | Téléviseur | Version |
|---|---|---|
| `ma.laplateforme.tvplayerone_4.1.0_all.ipk` | LG | Store (sans licence ni prix) |
| `ma.laplateforme.tvplayerone.direct_4.1.0_all.ipk` | LG | Hors store (licence, écran d'expiration) |
| `TVPlayerOne-4.1.0-store-NON-SIGNE.wgt` | Samsung | Store, **à signer** |
| `TVPlayerOne-4.1.0-hors-store-NON-SIGNE.wgt` | Samsung | Hors store, **à signer** |

Les deux versions ont des identifiants différents : elles peuvent être installées côte à côte sur le même téléviseur.

---

## LG (webOS)

### Une seule fois
1. Créer un compte sur **webostv.developer.lge.com** (gratuit).
2. Sur le téléviseur : LG Content Store → installer l'appli **Developer Mode** → s'y connecter avec ce compte →
   activer **Dev Mode Status**. Le téléviseur redémarre.
3. Rouvrir Developer Mode, activer **Key Server**, noter l'adresse IP affichée.
4. Sur l'ordinateur, installer Node.js puis les outils LG :
   ```
   npm install -g @webos-tools/cli
   ```
5. Déclarer le téléviseur (port **9922**, utilisateur **prisoner**, sans mot de passe) :
   ```
   ares-setup-device --add tv --info "{'host':'<IP_DU_TV>','port':'9922','username':'prisoner'}"
   ares-novacom --device tv --getkey
   ```
   Saisir la phrase de 6 caractères affichée sur le téléviseur (attention aux majuscules).

### À chaque version
```
ares-install --device tv ma.laplateforme.tvplayerone_4.1.0_all.ipk
ares-launch  --device tv ma.laplateforme.tvplayerone
```
Version hors store : remplacer par `ma.laplateforme.tvplayerone.direct_4.1.0_all.ipk` et `ma.laplateforme.tvplayerone.direct`.

### À savoir
- La session du mode développeur est limitée dans le temps. Avant chaque recette, vérifier le compteur
  « Remain Session » dans l'appli Developer Mode et appuyer sur **EXTEND**.
- Si la session expire, LG **supprime les applis installées** : il suffit de les réinstaller.
- Une nouvelle installation remplace l'ancienne en gardant les playlists, favoris et réglages.

---

## Samsung (Tizen)

Samsung refuse toute appli qui n'est pas signée par un certificat lié **à votre compte Samsung et au téléviseur**.
Je ne peux pas faire cette étape à votre place : le certificat est rattaché à votre identité.

### Une seule fois
1. Sur l'ordinateur, installer **Tizen Studio** (avec l'option « CLI ») puis, dans le Package Manager,
   l'extension **Samsung Certificate Extension** et **TV Extensions**.
2. Relever l'adresse IP de l'ordinateur.
3. Sur le téléviseur : **Apps** → taper **1 2 3 4 5** avec la télécommande → **Developer mode : On** →
   saisir l'IP de l'ordinateur → **redémarrer** le téléviseur (débrancher 30 s si besoin).
4. Relever le **DUID** du téléviseur : Menu → Assistance → À propos de ce téléviseur (ou Contacter Samsung).
5. Dans Tizen Studio → **Certificate Manager** → « + » → **Samsung** → **TV** :
   - créer un certificat auteur (connexion à votre compte Samsung) ;
   - créer un certificat distributeur en ajoutant le DUID du téléviseur ;
   - nommer le profil, par exemple `tvplayerone`.
   **Sauvegarder le fichier `author.p12` et son mot de passe dans un endroit sûr** : toutes les mises à jour
   doivent être signées avec le même certificat auteur. Ne me transmettez jamais ce fichier ni ce mot de passe.
6. Connecter le téléviseur :
   ```
   sdb connect <IP_DU_TV>
   ```
   Puis dans Device Manager, clic droit sur le téléviseur → **Permit to install applications**.

### À chaque version
Les paquets livrés sont **non signés**. On les signe avec votre profil, à partir du code :
```
npm ci
npm run build            # version store ;  LICENSED=1 npm run build  pour la version hors store
PROFILE=tvplayerone sh tools/sign-tizen.sh
tizen install -n out/pkg/TVPlayerOne-4.1.0-store.wgt -t <nom_du_téléviseur_dans_sdb>
tizen run -p TVPOneLpMa.TVPlayerOne -t <nom_du_téléviseur_dans_sdb>
```
Version hors store : l'identifiant de lancement est `TVPOneLpDr.TVPlayerOne`.
`sdb devices` donne le nom du téléviseur.

### À savoir
- Un autre téléviseur Samsung = ajouter son DUID au certificat distributeur et re-signer.
- L'installation par clé USB n'est plus acceptée par Samsung.

---

## Pendant la recette

- Pour tester sans vos vrais abonnements, lancer sur l'ordinateur le serveur de flux de test :
  ```
  sh tests/fixtures/make-media.sh   # nécessite ffmpeg
  HOST=0.0.0.0 node tests/fixtures/server.mjs   # playlist Xtream : http://<IP_ORDINATEUR>:8099, identifiant demo / essai
  ```
- Le **Diagnostic vidéo** (Réglages avancés) affiche le moteur, la résolution, le débit et les coupures :
  une photo de cet écran sur chaque téléviseur m'aide à remplir la matrice de compatibilité.
- Désinstaller : `ares-uninstall --device tv <id>` (LG) ou `tizen uninstall -p <id> -t <téléviseur>` (Samsung).
