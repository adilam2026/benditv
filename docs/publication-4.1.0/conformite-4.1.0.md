# Vérification des règles Samsung et LG pour TVPlayer One 4.1.0 (version Store)

État au 27/12/2026. **Aucune soumission n'a été faite** : elle attend votre recette et votre validation sur de vrais téléviseurs.
Sources : documentation officielle Samsung Developers et LG webOS TV Developer (liens dans `recherche-stores.md`).

Légende : **Conforme** (fait dans le code, vérifié dans le navigateur) · **À vérifier sur TV** · **À faire par vous** · **Ouvert**.

## 1. Règles communes aux deux stores

| Règle | Ce que fait TVPlayer One | Statut |
|---|---|---|
| Lecteur sans contenu | Aucune chaîne, playlist ni logo de chaîne fourni. Fiche « lecteur multimédia, aucun contenu fourni » | Conforme |
| Pas de lien d'achat ni de prix dans la version Store | La version Store est compilée sans licence, essai, prix, revendeur ni écran d'expiration. Ces fonctions n'existent que dans la version hors store, avec un autre identifiant | Conforme |
| Aucun code téléchargé | La configuration à distance ne transporte que des champs prévus (textes, réglages). Aucun script n'est chargé depuis Internet | Conforme |
| Identifiants de l'utilisateur protégés | Les identifiants Xtream et portail restent sur le téléviseur ; aucun identifiant codé en dur dans l'appli | Conforme |
| Testable par le store | Fournir une **playlist de démonstration légale** et le **code PIN administrateur** du mode Récepteur | À faire par vous |
| Politique de confidentialité et conditions | Pages FR/EN prêtes dans `legal/` (identifiant aléatoire du téléviseur, portail, aucun traceur). Mise en ligne sur laplateforme.ma après ton accord | Prêt, à mettre en ligne |
| Démarrage automatique au lancement du téléviseur | Non disponible pour une appli de store : affiché « Non disponible » | Conforme |

## 2. Samsung (certification TV Seller Office)

| Exigence | Ce que fait TVPlayer One | Statut |
|---|---|---|
| Lancement en 10 s au maximum (idéal 5 s) | 0,05 s (démarrage en cache) dans le navigateur ; à mesurer sur un modèle 2020 | À vérifier sur TV |
| Retour sur l'accueil : fenêtre de confirmation de sortie | « Quitter TVPlayer One ? » ; sortie par `tizen.application…exit()` | Conforme |
| Retour sur une page : revient à la page précédente | Oui dans tous les écrans | Conforme |
| Appui long sur Retour non capté | L'appli ne capte que l'appui simple | Conforme |
| Reprise après passage en arrière-plan | Lecture suspendue puis reprise, bibliothèque sauvegardée | À vérifier sur TV |
| Message en cas de coupure réseau | Message affiché tant que la connexion n'est pas revenue | Conforme |
| Pas d'économiseur d'écran pendant la vidéo | Économiseur coupé à la première image, rétabli à l'arrêt | À vérifier sur TV |
| Désinstallation efface les données | Données dans le stockage de l'appli, effacées par le système | Conforme |
| Privilèges déclarés | internet, tv.inputdevice, productinfo | Conforme |
| Mémoire : 300 Mo (FHD) / 380 Mo (UHD) | 14 Mo de mémoire JavaScript dans le navigateur avec 1 208 chaînes ; listes virtualisées | À vérifier sur TV |
| Icônes, grandes images, captures, « UI description » PPTX | Prêts dans `samsung/` (PPTX sans animation, 18 diapositives) | Prêt |
| **Publication hors États-Unis** | Exige un accord **Partner Seller** avec le Content Manager Samsung local | **Ouvert, bloquant pour le Maroc** |

## 3. LG (App Self Checklist, Seller Lounge)

| Exigence | Ce que fait TVPlayer One | Statut |
|---|---|---|
| Tout utilisable avec les 4 flèches, OK et Retour | Oui, parcours complet testé au clavier | Conforme |
| Utilisable au pointeur de la Magic Remote, sélection visible | Pointeur et molette pris en charge, effet de sélection identique | À vérifier sur TV |
| Une seule balise vidéo | Un seul lecteur pour toute l'appli | Conforme |
| Boutons ≥ 75×75 px et texte ≥ 20 px en 1080p | Interface 1920×1080 ; plus petit texte mesuré : 23 px en 1080p | À vérifier sur TV |
| Indicateur de chargement, jamais d'écran noir | Indicateur pendant chaque ouverture, message clair en cas d'échec | Conforme |
| Retour sur l'accueil | Fenêtre de sortie, puis `webOS.platformBack()` (comportement du système) | À confirmer avec LG (sources contradictoires) |
| `appinfo.json` complet (id, icônes 80 et 130, version, splash) | Oui ; `requiredACG` vide (aucune API système sensible) | Conforme |
| Chaque mise à jour revalidée par LG | Prévoir le délai à chaque version | À savoir |
| App Self Checklist remplie avec de vrais résultats | Grille prête dans `recette-tv-4.1.0.md`, à remplir pendant ta recette | À faire pendant la recette |

## 4. Ce qui reste avant toute soumission

1. Votre recette sur au moins un Samsung et un LG, avec la matrice remplie.
2. Samsung : demande Partner Seller pour le Maroc (brouillon dans `samsung-partner-seller.md`, envoi avec ton accord).
3. LG : vérifier dans le Seller Lounge que le Maroc est accepté et s'il y a des frais.
4. Mettre en ligne la politique de confidentialité et les conditions (pages prêtes, publication avec ton accord).
5. Vérifier la marque « TVPlayer One » (déjà prévu avant la publication Android).
6. Ensuite seulement : création des fiches et soumission, par vous.
