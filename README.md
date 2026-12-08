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
- **Scan de la boîte** : le petit code Datamatrix donne le médicament exact, le lot et la date de péremption. La recherche par nom marche aussi.
- La base publique des médicaments (ANSM, environ 16 000 médicaments) se télécharge une seule fois. Ensuite la recherche et le scan fonctionnent sans Internet.
- Lien direct vers la notice officielle.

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
- Internet ne sert qu'à deux choses : télécharger la base publique des médicaments et vérifier les mises à jour sur GitHub.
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
Les informations viennent de ce que saisit l'utilisateur et de la base publique des médicaments.
Suivez toujours l'ordonnance et la notice.

## Licence

[GPL-3.0](LICENSE).
