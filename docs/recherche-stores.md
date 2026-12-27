# TVPlayer One TV : règles de publication Samsung et LG, et installation en mode développeur

Recherche documentaire du 27/12/2026. **Aucune soumission ni création de compte n'a été faite.** Ces étapes appartiennent à Adil, après sa recette sur de vrais téléviseurs.

**Légende** : **[OFF]** documentation officielle · **[COM]** forum, presse ou projet communautaire · **[À VÉRIFIER]** non confirmé.

---

## 1. Samsung : TV Seller Office (Samsung Apps TV Seller Office)

### 1.1 Compte et pays : le point bloquant

| Sujet | Ce que dit Samsung |
|---|---|
| Connexion | Avec un **compte Samsung** : « You can sign up for and log in to Samsung Apps TV Seller Office with your Samsung Account » [OFF] |
| Deux statuts | **Public Seller** ou **Partner Seller**. Il n'existe pas de catégorie « particulier » ou « société » distincte ; le formulaire d'inscription demande « Enter the location of your company » [OFF] |
| Public Seller | « Public Sellers can launch TV application services only in the United States. » [OFF] |
| Partner Seller | « To launch an application outside the United States or use certain APIs, you must have a Partner Seller membership. » Il faut **signer un accord avec le « Content Manager » Samsung local** : « you must sign an agreement with your local Samsung Content Manager » [OFF] |
| Pays de la boutique | La boutique d'un téléviseur dépend de son **code modèle**, pas de l'endroit où il se trouve (un téléviseur acheté au Brésil garde la boutique brésilienne) [OFF] |
| Coordonnées du Content Manager | À demander par un ticket **1:1 Q&A** dans le Seller Office ; il n'y a pas de support téléphonique [OFF] |
| Forum Samsung (réponse du Developer Relations) | Un compte public ne distribue qu'aux États-Unis ; pour d'autres pays, il faut un contrat de partenariat avec Samsung ou sa filiale locale. Il existe une exception, mais elle « is meant for large corporations with legal departments » [COM, quasi-officiel] |

**Conclusion pour le Maroc :** un particulier marocain peut, a priori, ouvrir un compte Seller Office (il suffit d'un compte Samsung). Mais sans accord de partenariat, il **ne publie qu'aux États-Unis**. Les téléviseurs vendus au Maroc ne verraient donc pas l'appli. Pour publier au Maroc, il faut obtenir l'accord du Content Manager Samsung de la région (Afrique du Nord). Aucune page officielle ne dit si ce partenariat est ouvert à un particulier ou réservé aux sociétés **[À VÉRIFIER par ticket 1:1 Q&A]**. Une société (par exemple LaPlateforme.ma, si elle est immatriculée) aura sans doute plus de chances. Que la boutique marocaine existe pour les applis TV est probable, mais **[À VÉRIFIER]**.

**Frais :** aucun frais d'inscription n'apparaît dans les pages lues. Le partage de revenus et les paiements relèvent du Content Manager (« For business-related information, contact your local Samsung Content Manager ») [OFF]. **[À VÉRIFIER]**

### 1.2 Processus de publication [OFF]
1. Préparer le **package WGT**, les icônes (1920×1080 premier plan en PNG + arrière-plan en PNG ou JPG, et 512×423 en PNG, 300 Ko maximum chacune), des captures (1280×720 ou 1920×1080 en JPG, 500 Ko maximum) et une **« UI description » au format PPTX**.
2. Créer l'appli dans le Seller Office (cela génère son identifiant), puis téléverser le package. Un pré-test automatique vérifie la configuration.
3. Saisir la fiche : textes par langue, pays de service, facturation, **informations de test**.
4. Demander la publication en choisissant les **gammes de téléviseurs** (model groups). Samsung fait une revue puis un test de vérification sur un appareil de chaque gamme choisie.
5. En cas de défaut, il faut corriger et soumettre une nouvelle version. Une bêta est possible avant la publication.

**Délais :** non chiffrés. « depends on tester availability » et du nombre de tours de correction. Les jours fériés des équipes QA peuvent rallonger le délai [OFF]. **[À VÉRIFIER]**

**Point clé pour un lecteur IPTV :** « If a feature cannot be tested, it causes application certification to fail with critical defects. » Et : « you must provide test account credentials, such as PIN codes » [OFF]. Il faudra donc fournir **une playlist de démonstration légale et durable** (par exemple celle de laplateforme.ma/benditv) et le **code PIN administrateur du mode Récepteur** dans le fichier de description PPTX.

### 1.3 Exigences techniques [OFF]
- **Durée de démarrage** : « The application must take at most 10 seconds to launch, from clicking the application icon to displaying its first page. » L'idéal est 5 s.
- **Touche Retour** : sur une page de détail, elle ramène à la page précédente. Sur la page d'accueil, elle **doit afficher une fenêtre de confirmation de sortie en HTML** ; l'appli ne se ferme que si l'utilisateur choisit « Oui » (`tizen.application.getCurrentApplication().exit()`). Il ne faut pas capter l'appui long sur Retour, qui force la fermeture.
- **Multitâche** obligatoire : l'appli doit reprendre là où elle en était après un passage en arrière-plan.
- **Réseau** : en cas de coupure, une fenêtre doit prévenir l'utilisateur.
- **Lecture** : pas d'économiseur d'écran pendant la vidéo, et des sous-titres synchronisés quand il y en a.
- **Désinstallation** : elle doit effacer toutes les données de l'appli.
- **Privilèges** : ceux des API sensibles doivent être déclarés dans `config.xml`. Pour TVPlayer One, ce serait probablement `http://tizen.org/privilege/internet`, `http://tizen.org/privilege/tv.inputdevice` (touches de la télécommande) et `http://developer.samsung.com/privilege/productinfo` (DUID ; niveau « Public » confirmé) [**liste à confirmer**]. AVPlay ne demande un privilège (`drmplay`) que pour les DRM.
- **Taille d'écran** à déclarer dans la balise `feature` de config.xml. Interface en 1920×1080.
- **Mémoire** : 380 Mo (UHD) ou 300 Mo (FHD) au maximum.

### 1.4 Politique de contenu et lecteurs IPTV
- **Texte officiel trouvé (FAQ Application Registration) :** « Your application must not contain violent or pornographic content, or abusive language. » et « Applications that violate the content policy can be terminated. » ; « Applications with an 18+ age rating cannot be published in Korea, Saudi Arabia, or the United Arab Emirates. » [OFF, lu le 27/12/2026]
- **Je n'ai trouvé aucune règle officielle publique de Samsung visant les lecteurs IPTV**, ni l'obligation de prouver des droits sur le contenu, ni l'interdiction de saisir une playlist. **[À VÉRIFIER auprès du Content Manager]**
- Indices [COM] : l'appli « Smart IPTV » a disparu de nombreux téléviseurs Samsung en juin 2019, **sans explication officielle**. À l'inverse, **IPTV Smarters est en vente sur la boutique TV Samsung américaine** (mise à jour du 25/10/2023), avec ce texte : « IPTV Smarters does not supply or include any media or content » et « Users must have their own content ». Les lecteurs neutres sont donc possibles aux États-Unis, mais Samsung peut retirer une appli à sa discrétion.
- Bonnes pratiques à appliquer : une fiche qui dit clairement « lecteur, aucun contenu fourni », aucune chaîne préinstallée, aucun logo de chaîne dans les captures, aucun lien vers des vendeurs d'abonnements IPTV. La version vendue en dehors des stores (licences, revendeurs) ne doit pas transparaître dans l'appli TV.

---

## 2. LG : LG Seller Lounge (seller.lgappstv.com)

### 2.1 Compte et pays
| Sujet | Ce que dit LG |
|---|---|
| Types de vendeurs | **Individual** : « Sellers who sign up under a personal name to submit and sell apps ». **Corporate** : « Sellers who sign up under a licensed business title » [OFF] |
| Diffusion | LG Apps est « accessible in 36 countries across the world » [OFF]. La liste des pays n'a pas été trouvée. **Maroc [À VÉRIFIER]** |
| Pays d'inscription du vendeur | Non précisé. LG renvoie les questions de soumission vers le **1:1 Q&A** du Seller Lounge [COM, réponse de l'équipe LG du 22/07/2024] |
| Frais | Non trouvés **[À VÉRIFIER]** |
| Site seller.lgappstv.com | **Illisible** : l'accès automatique est refusé par le site (robots). Je ne l'ai pas consulté |

Un particulier peut donc être vendeur chez LG (« Individual »). Il reste à confirmer que le Maroc est accepté comme pays du vendeur et comme pays de diffusion.

### 2.2 Processus de validation [OFF]
- Soumission dans le Seller Lounge **avec la « App Self Checklist » remplie** : « It is mandatory to upload this checklist filled with your app's actual test results ».
- LG mène trois tests : **pré-test**, **test fonctionnel** (« works as expected without errors ») et **test de contenu** (« rule out any possibility of containing inappropriate content »). En cas d'échec, l'appli est renvoyée avec la liste des problèmes.
- **Chaque mise à jour repasse par une validation** : « even though your app is once approved, that doesn't mean its updates or later versions are too ».
- Délais : non publiés **[À VÉRIFIER]**.

### 2.3 Exigences techniques
- **appinfo.json**, champs obligatoires : `id` (non modifiable après publication), `title`, `type: "web"`, `main`, `icon` **80×80 PNG**, `version` (x.y.z, unique à chaque envoi). Recommandé : `largeIcon` **130×130 PNG**, `vendor`, `resolution` (1920×1080 par défaut ; pas d'UHD pour l'interface), `splashBackground` 1920×1080 [OFF].
- **Touche Retour** : avec `disableBackHistoryAPI: true`, l'appli reçoit elle-même l'événement Retour [OFF]. **Les sources officielles se contredisent sur la page d'accueil** :
  - le guide « Back Button » dit : sur webOS 6.0 et après, « show a popup asking whether to exit the app » ; sur 5.0 et avant, « launch the Home launcher » ;
  - la Self Checklist dit, pour webOS 23 à 25 seulement : « A click on the Back button on the entry page of the app must display the Home screen ».
  - **[À VÉRIFIER]** auprès du 1:1 Q&A. Par prudence, `webOS.platformBack()` applique le comportement par défaut du système.
- Checklist obligatoire : toute l'interface doit être utilisable avec les **4 flèches, OK et Retour**, **et avec le pointeur de la Magic Remote**, avec un **effet de sélection visible** sur chaque élément. Recommandé : boutons d'au moins 75×75 px et texte d'au moins 20 px en 1080p, un indicateur de chargement (jamais d'écran noir), une molette qui défile dans le bon sens, des commandes de lecture à l'écran [OFF].
- Données sensibles : ne jamais coder en dur d'identifiants ou de jetons, et chiffrer ce qui est sensible [OFF]. Cela s'applique aux identifiants Xtream de l'utilisateur.
- Durée de démarrage : aucune limite chiffrée trouvée chez LG **[À VÉRIFIER]**. Visons les 10 s de Samsung au maximum.

### 2.4 Politique de contenu et lecteurs IPTV
- La Self Checklist interdit notamment les contenus sexuels, la violence réaliste, les discriminations, les contenus qui « aims to commit crime », la drogue et les jeux d'argent [OFF].
- **Je n'ai trouvé aucune règle LG publique sur les lecteurs IPTV ou la saisie de playlists.** Des lecteurs IPTV tiers semblent présents sur la boutique LG d'après des sites non officiels **[À VÉRIFIER dans la boutique, sur un téléviseur]**. Le test de contenu exige que le testeur puisse tout vérifier : il faut donc fournir la **playlist de démonstration** et le **PIN**.

---

## 3. Installer sur un vrai téléviseur en mode développeur (sans passer par un store)

### 3.1 Samsung (Tizen)
Pré-requis : un **ordinateur** (Windows, macOS ou Linux) **sur le même réseau** que le téléviseur, Tizen Studio avec l'extension « Samsung Certificate » (ou au minimum les outils en ligne de commande), et un **compte Samsung**.
1. Sur le téléviseur : Smart Hub → **Apps** → taper **12345** → Developer mode **On** → saisir l'**adresse IP de l'ordinateur** → **redémarrer** le téléviseur [OFF]. Sur certains modèles, il faut saisir l'adresse IP à l'envers [COM].
2. Relever le **DUID** du téléviseur (Menu → Support → Contact Samsung → Unique Device ID) [OFF].
3. Dans Tizen Studio → Certificate Manager : créer un **certificat auteur** (connexion au compte Samsung) et un **certificat distributeur** contenant le DUID [OFF]. **Sauvegarder `author.p12`** : toute mise à jour doit être signée avec le même certificat auteur [OFF]. Sur les modèles Tizen 7 et après, le compte Samsung est indispensable [COM].
4. Connecter le téléviseur : Device Manager → « + » (IP du téléviseur), ou `sdb connect <IP_TV>` en ligne de commande. Ensuite, clic droit sur le téléviseur → **« Permit to install applications »** [OFF].
5. Empaqueter puis installer [OFF] :
   ```
   tizen package -t wgt -s <profil_certificat> -- <dossier>/.buildResult
   tizen install -t <nom_cible_sdb> --name TVPlayerOne.wgt -- <dossier>
   tizen run -t <nom_cible_sdb> -p <id_application>
   ```
- L'installation par clé USB n'est plus prise en charge : « installing applications or widgets through USB is no longer supported » [OFF].
- **Sans ordinateur ?** Il n'existe pas de méthode officielle. Le téléviseur doit trouver une machine qui exécute `sdb` à l'adresse IP saisie. Une petite machine Linux (Raspberry Pi) peut faire l'affaire. Un téléphone Android avec Termux n'est pas documenté **[À VÉRIFIER]**. Les outils communautaires (par exemple l'installateur Jellyfin pour Samsung) tournent eux aussi sur ordinateur.

### 3.2 LG (webOS)
Pré-requis : un **compte LG Developer**, un téléviseur connecté à Internet, et un **ordinateur** sur le même réseau avec le webOS CLI (`ares-*`) ou **webOS Dev Manager** (Windows, macOS ou Linux ; pas de version mobile) [OFF/COM].
1. Sur le téléviseur : installer l'appli **« Developer Mode »** depuis LG Apps, s'y connecter avec le compte LG Developer, activer **Dev Mode Status**. Le téléviseur redémarre [OFF].
2. Sur l'ordinateur : `ares-setup-device` → add → IP du téléviseur, port **9922**, utilisateur **prisoner**, sans mot de passe [OFF].
3. Sur le téléviseur, appuyer sur **Key Server**. Sur l'ordinateur, lancer `ares-novacom --device tv --getkey`, puis saisir la **phrase de 6 caractères** affichée sur le téléviseur (sensible à la casse) [OFF].
4. Puis :
   ```
   ares-package <dossier_app>
   ares-install --device tv ma.laplateforme.tvplayerone_4.0.0_all.ipk
   ares-launch --device tv <id_app>
   ```
- **Durée de la session** : limitée, avec un bouton **EXTEND** dans l'appli Developer Mode. « If the session time runs out, you cannot extend the session time » [OFF]. LG ne donne pas de chiffre. webosbrew indique **1000 h** [COM] ; l'ancienne règle souvent citée était de 50 h. **[À VÉRIFIER sur le téléviseur]**
- Le mode développeur se coupe après 10 redémarrages sans réseau, ou quand la session expire. **Les applis installées sont alors supprimées** [OFF]. Avant chaque recette, il faut vérifier le compteur « Remain Session ».
- **Sans ordinateur ?** Pas de méthode officielle : l'installation passe par SSH (port 9922) depuis un poste équipé d'`ares` ou de Dev Manager. Une machine Linux sur le réseau local (Raspberry Pi) convient. Un téléphone : **[À VÉRIFIER]**.

---

## 4. Ce que cela implique pour le projet
1. **Samsung hors États-Unis = partenariat obligatoire.** Avant tout dépôt, il faut ouvrir un ticket 1:1 Q&A pour obtenir le Content Manager local et demander si un particulier ou une société marocaine peut devenir Partner Seller pour la boutique Maroc.
2. **LG accepte les vendeurs particuliers.** Il reste à confirmer que le Maroc est accepté et à connaître les frais (1:1 Q&A du Seller Lounge).
3. Aucune règle officielle trouvée n'interdit un lecteur IPTV neutre. Mais aucune ne le garantit non plus, et Samsung a déjà retiré un lecteur IPTV (2019) sans explication. Il faut préparer une fiche « lecteur seul », une playlist de démo légale et le PIN de test.
4. Pour la recette sur vrais téléviseurs, Adil aura besoin d'un ordinateur (ou d'un Raspberry Pi) sur son réseau, d'un compte Samsung et d'un compte LG Developer. Ces comptes sont à créer par lui.

---

## Sources (consultées les 26–27/12/2026)
Samsung, officiel :
- Becoming Partners : https://developer.samsung.com/tv-seller-office/guides/membership/becoming-partner.html
- Becoming Seller Office Member : https://developer.samsung.com/tv-seller-office/guides/membership/becoming-seller-office-member.html
- Membership Q&A : https://developer.samsung.com/tv-seller-office/faq/tv-seller-office-membership.html
- Common Q&A : https://developer.samsung.com/tv-seller-office/faq/tv-seller-office-use.html
- Application Publication Process : https://developer.samsung.com/tv-seller-office/application-publication-process.html
- Application Registration Q&A : https://developer.samsung.com/tv-seller-office/faq/application-registration.html
- Certification Process Q&A : https://developer.samsung.com/tv-seller-office/faq/certification-process.html
- Launch Checklist : https://developer.samsung.com/SmartTV/develop/distribute/launch-checklist.html
- Mandatory Features : https://developer.samsung.com/smarttv/develop/development-checklist/mandatory-features.html
- Terminating Applications : https://developer.samsung.com/tv/develop/guides/fundamentals/terminating-applications
- TV Device (mode développeur) : https://developer.samsung.com/tv/develop/getting-started/using-sdk/tv-device
- Creating Certificates : https://developer.samsung.com/tv/develop/getting-started/setting-up-sdk/creating-certificates
- Command Line Interface : https://developer.samsung.com/smarttv/develop/getting-started/using-sdk/command-line-interface.html
- Fiche IPTV Smarters sur la boutique Samsung US : https://www.samsung.com/us/appstore/app/G18365012381

LG, officiel :
- App Ecosystem : https://webostv.developer.lge.com/distribute/app-ecosystem
- App Approval Process : https://webostv.developer.lge.com/distribute/app-approval-process
- App Self Checklist : https://webostv.developer.lge.com/distribute/app-self-checklist
- Back Button : https://webostv.developer.lge.com/develop/guides/back-button
- appinfo.json : https://webostv.developer.lge.com/develop/references/appinfo-json
- Icon : https://webostv.developer.lge.com/develop/guides/icon
- Developer Mode App : https://webostv.developer.lge.com/develop/getting-started/developer-mode-app
- CLI Developer Guide : https://webostv.developer.lge.com/develop/tools/cli-dev-guide
- seller.lgappstv.com : **non lisible** (accès automatique refusé)

Communautaires :
- Forum Samsung, pays de service : https://forum.developer.samsung.com/t/submit-service-countries/28371
- Forum LG, choix de la région (22/07/2024) : https://forum.webostv.developer.lge.com/t/i-want-to-submit-the-app-to-the-south-african-market-which-region-should-i-choose/8514
- Retrait de Smart IPTV chez Samsung (06/06/2019) : https://www.satandpcguy.com/2019/06/06/smart-iptv-app-removed-from-samsung-tvs/
- webosbrew, durée du mode développeur : https://www.webosbrew.org/devmode/
- webOS Dev Manager : https://github.com/webosbrew/dev-manager-desktop
- Installateur Jellyfin pour Samsung (FAQ) : https://github.com/Jellyfin2Samsung/Samsung-Jellyfin-Installer/wiki/FAQ
