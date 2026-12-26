# Médifiche

**Arriver chez le médecin avec tout ce qu'il faut savoir, en une page.**

Médifiche ne remplace pas une consultation. Elle vous aide à la préparer et à aller vite :
vous notez au fil des jours vos prises de médicaments, vos symptômes et vos mesures, puis
l'application en tire une **fiche de consultation** claire. Vous l'envoyez au médecin avant le
rendez-vous, ou vous la lui montrez sur le téléphone pendant la consultation.

![Aperçu](docs/apercu.png)

<img src="docs/pdf.png" width="420" alt="Fiche de consultation PDF">

*Captures faites avec des données de démonstration.*

## Ce que fait l'application

### Pilulier
- Rappels à heure fixe, avec les boutons **Pris**, **Plus tard** et **Sauter** directement dans la notification. Le rappel revient tant que la prise n'est pas notée.
- Traitements « si besoin » avec un maximum par jour.
- Suivi du stock : vous êtes prévenu avant la fin de la boîte et avant la fin de l'ordonnance.
- **Scan de la boîte** : le petit code carré (Datamatrix) donne le médicament exact, le lot et la date de péremption. Si le carré ne se lit pas, l'appli lit les écritures à côté (PC, Lot, EXP) et vous les fait vérifier. La recherche par nom marche aussi.
- La base publique des médicaments (ANSM, environ 16 000 médicaments) se télécharge une fois, puis se met à jour toute seule chaque mois en Wi-Fi. La recherche et le scan fonctionnent sans Internet.
- Lien direct vers la notice officielle.

- **Effet du traitement** : chaque début, changement de dose ou arrêt est daté. Deux semaines plus tard, Médifiche demande si ça va mieux et s'il y a un effet gênant. Lien direct vers la déclaration officielle d'un effet indésirable.
- **Informations officielles (ANSM)** : rupture ou tension d'approvisionnement, information de sécurité, conditions de prescription, médicaments du même groupe générique. Une alerte apparaît si l'un de vos traitements est concerné.
- **Voyage** : ce qu'il faut emporter, ce qui manque, l'heure des prises sur place, une liste à cocher et la liste de vos traitements en PDF.
- **Prévenir un proche** (désactivé au départ) : un SMS part si une prise importante n'est pas notée à temps.
- **Lire une ordonnance** imprimée, en photo ou en PDF : chaque médicament et chaque dose sont montrés à côté de la photo, à vérifier un par un. Rien n'est ajouté sans vous. Chaque ligne est lue deux fois ; au moindre doute, la dose reste vide. L'écriture à la main n'est pas lue.
- Widget « Prochaine prise » et photos d'ordonnances rangées avec le traitement.

### Analyses de sang
- Ajoutez un compte rendu en **PDF**, en **photo** ou à la main. Vous pouvez aussi le partager depuis une autre appli.
- **Un dossier d'analyses** : choisissez-le une fois, sous-dossiers compris. Médifiche lit les documents et propose de les enregistrer. Elle ne les modifie jamais.
- **Comparaison** entre deux dates au choix : ce qui est en mieux, à surveiller ou sans vrai changement. Les unités différentes sont converties, et les petites variations habituelles d'une prise à l'autre ne comptent pas.
- Une courbe par analyse, avec les valeurs de référence **de votre laboratoire** et vos changements de traitement.
- Une explication simple : à quoi sert l'analyse et ce qui la fait souvent monter ou baisser.
- La lecture se fait sur le téléphone, sans Internet. Une photo peut être mal lue : les valeurs surprenantes sont signalées et vous vérifiez avant d'enregistrer.

### Suivis guidés et prévention
- Tension (3 mesures matin et soir pendant 3 jours), migraine, asthme, diabète, douleur, cycle : les bonnes questions, puis un résumé par mois en PDF.
- Vaccins et dépistages conseillés selon l'âge et le sexe, avec la source officielle.
- Import facultatif des mesures d'une montre, d'une balance ou d'un tensiomètre par Health Connect (lecture seule).

### Journal
- Noter un symptôme en quelques touches : intensité de 0 à 10, durée, zone, circonstances.
- Mesures : température, tension, pouls, saturation, glycémie, poids, débit expiratoire.
- Évènements (« nouveau travail », « arrêt du café »…) pour donner le contexte.
- Graphiques par symptôme et tendance (en hausse, en baisse ou stable).

### Fiche pour le médecin
- Vous préparez un rendez-vous : le motif en une ou deux phrases, puis vos questions.
- La fiche s'écrit toute seule. Elle contient :
  - un résumé « en bref » ;
  - vos allergies, bien en évidence ;
  - un tableau et une carte jour par jour de vos symptômes ;
  - vos mesures ;
  - vos traitements, avec la part des prises vraiment notées ;
  - vos antécédents, vos vaccins et vos questions ;
  - le journal détaillé.
- **Envoyer** : un PDF accompagné du résumé en texte, à transmettre par la messagerie du cabinet, Doctolib ou un e-mail.
- **Envoi chiffré** : le PDF part chiffré (AES-256-GCM) d'un côté, la clé de l'autre, en lien ou en QR code. Le médecin l'ouvre dans son navigateur avec [Pli](https://tmzvqs.github.io/Pli/), sans rien installer et sans serveur intermédiaire.
- **Envoi à [Carnet](https://github.com/TmzVQS/Carnet)** : reliez une fois le téléphone à l'ordinateur du médecin ou de la famille (un QR code), puis « Envoyer à … » : la fiche et les courbes (mesures, symptômes) arrivent chiffrées, rangées dans votre dossier, par le Wi-Fi ou par un fichier à envoyer.
- **Montrer au médecin** : la fiche en grands caractères ; l'écran reste allumé.
- Après la consultation, vous notez ce qu'a dit le médecin et vous ajoutez le traitement prescrit.

### Dossier et urgence
- Fiche santé pour toute la famille : groupe sanguin, allergies, antécédents, médecin traitant, contact d'urgence et vaccins avec leurs rappels.
- **Fiche d'urgence** avec un QR code, lisible par n'importe quel téléphone sans application. Elle peut rester affichée sur l'écran verrouillé.
- PDF du dossier complet, avec une carte d'urgence à découper pour le portefeuille.

### Armoire à pharmacie
- Les médicaments de la maison, avec leur date de péremption lue sur la boîte.
- Alertes pour ce qui est périmé ou bientôt périmé, et une liste de courses à partager.

## Vie privée
- Tout reste sur le téléphone : pas de compte, pas de cloud, pas de publicité, pas de statistiques.
- Internet ne sert qu'à trois choses : télécharger la base publique des médicaments (avec les ruptures et informations de sécurité), vérifier les mises à jour sur GitHub, et ouvrir une page officielle si vous le demandez.
- Les prises de sang sont lues par le téléphone lui-même. Rien n'est envoyé.
- L'accès aux SMS et à Health Connect n'est demandé que si vous activez ces fonctions. Un SMS n'est pas chiffré : par défaut, il ne cite pas le médicament.
- Les données sont exclues des sauvegardes Android. L'application a sa propre **sauvegarde chiffrée** (AES-GCM, protégée par un mot de passe), à partager ou à déposer dans un dossier.
- Verrouillage par empreinte ou par code du téléphone, au choix.

## Installation
Téléchargez l'APK de la dernière [release](../../releases/latest).
L'application vérifie ensuite toute seule s'il existe une nouvelle version et l'installe.

Android 9 ou plus récent.

## Compilation
```sh
./gradlew :app:assembleDebug             # APK de test
./gradlew :app:testDebugUnitTest         # tests unitaires
./gradlew :app:connectedDebugAndroidTest # tests sur un appareil ou un émulateur (remplissent l'app avec des données de démo)
scripts/release.sh 1.0.1 "Notes"         # APK signé + release GitHub
```

La signature de release lit `keystore.properties`, qui n'est pas versionné.

## Avertissement
Médifiche ne donne aucun conseil médical et ne pose aucun diagnostic.
Elle ne vérifie ni les doses ni les interactions, et n'interprète pas vos analyses : elle les compare aux valeurs de votre laboratoire.
Les informations viennent de ce que saisit l'utilisateur et de la base publique des médicaments.
Suivez toujours l'ordonnance et la notice.

## Bibliothèques

PDFBox-Android, Tesseract et ZXing (Apache 2.0).

## Licence

[GPL-3.0](LICENSE).
