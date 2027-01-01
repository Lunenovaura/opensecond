# Cahier des charges — « Une seconde » (nom provisoire)

Dernière mise à jour : 1er janvier 2027 (retours du premier test d'Anthony intégrés). Ce document rassemble **toutes les décisions prises**. On le met à jour à chaque nouvelle décision, pour ne pas revenir sur ce qui est tranché.

## 1. Vision

Un journal vidéo « une seconde par jour » :

- **libre et gratuit** (licence AGPL), partagé sur GitHub ;
- **l'appli Android est le produit principal** : elle fonctionne seule, même sans réseau ni serveur ;
- **la synchronisation est une option**, avec plusieurs choix gratuits (Google Drive, NAS, serveur Docker, dossier synchronisé) pour ne jamais perdre ses vidéos ;
- **utilisable par des gens pas à l'aise avec l'informatique** ;
- **aucune exposition sur Internet nécessaire**.

Objectif d'usage : avoir **une belle vidéo à la fin de l'année** (ou du mois, ou de la semaine), avec une seconde pour chaque jour.

## 2. Architecture

```
            📱 Appli Android (fonctionne seule)
   filmer · réserve · agenda · flammes · rappels · widgets · montage · export MP4
                                   │
                  synchronisation en option (au choix)
     ┌──────────────┬──────────────┼───────────────┬───────────────────┐
  Google Drive   NAS (WebDAV)    Serveur Docker     Dossier du téléphone
                 Synology,       « Une seconde »    (Syncthing, FolderSync,
                 Nextcloud…      + montage sur PC    Autosync…)
```

Les fichiers sont rangés selon un **format ouvert**, décrit dans [`FORMAT-JOURNAL.md`](FORMAT-JOURNAL.md), identique partout.

## 3. Fonctions de la version 1

### Au quotidien
- **Une seule seconde par jour** (pas de réserve : c'est l'utilisateur qui décide ce qu'il met chaque jour). Ajouter une autre vidéo à un jour **remplace** la précédente, qui part 30 jours à la corbeille.
- **Bouton caméra flottant** (＋ 📷, en bas à droite de l'agenda) : filmer ou photographier **tout de suite** pour aujourd'hui.
- **Toucher la case d'un jour** : choisir ce qu'on y met. On propose en premier les vidéos et photos prises ce jour-là, mais on peut prendre n'importe quel fichier de la galerie (même d'il y a 15 jours).
- **Photos** acceptées, avec un léger zoom animé dans le film.
- **La date** : c'est toujours le jour choisi par l'utilisateur qui compte, même si le fichier date d'un autre jour.
- **Choisir le moment** : une **bande d'images** de la vidéo (comme un logiciel de montage) avec un cadre à faire glisser.
- **Aperçu au format du film** : la vidéo s'affiche dans le cadre exact du film (pas de bandes noires inutiles).
- **Réglages par séquence** : rotation, « mettre le son en avant », légende. Le son est toujours gardé.
- **Agenda** avec un pictogramme **nuage ☁✓** quand la seconde est sauvegardée sur le serveur ; vue année (365 miniatures) ; souvenirs « il y a 1 an ».
- **Série** 🔥 : jours remplis d'affilée, record, paliers. Un jour rempli en retard compte quand même : la flamme ne s'éteint que s'il manque vraiment un jour. Pas de joker.
- **Rappels** : autant de notifications que voulu, aux heures choisies, seulement si la seconde du jour manque. Flammes et rappels désactivables.
- **Widgets** : la série 🔥, et « Ajouter la seconde du jour ».

### Réglages globaux « Mon film »
- **Durée de chaque seconde** (1 / 1,5 / 2 / 3 s) : réglée une fois, appliquée à toutes les vidéos ajoutées ensuite.
- **Format du film** (paysage 16:9, portrait 9:16, carré 1:1, vertical 4:5) et **adaptation** des vidéos qui n'ont pas ce format (fond flouté, recadrage/zoom, bandes noires).
- **Le format peut changer dans le temps** : « à partir du 1er janvier 2027, portrait ». Les vidéos ne sont jamais modifiées, le format s'applique au montage.
- Thème clair / sombre / automatique (suit le système), choisi par appareil dans Réglages → Apparence. ✅

### Spécifique à l'appli Android
- **La caméra intégrée cadre déjà au format du film** : si le film est en paysage, l'écran de prise de vue montre un cadre paysage même téléphone tenu droit, pour inciter à tourner le téléphone.
- **Vidéos filmées dans l'appli copiées dans la galerie** (dossier « Une seconde »), visibles dans Google Photos ou n'importe quelle galerie.
- **Suggestions de la galerie** : en touchant un jour, l'appli affiche directement les vidéos et photos du téléphone prises ce jour-là.
- **Pictogramme « contenu à importer »** sur les jours de l'agenda où rien n'a été ajouté mais où la galerie contient des vidéos ou photos : on voit d'un coup d'œil les jours à rattraper (et on sauve sa flamme).

### Montage et export
- **Résultat** : un **fichier MP4**. Chacun en fait ce qu'il veut ensuite (Instagram, YouTube…).
- **Période** : année, mois, semaine ou dates libres.
- **Format** : celui des réglages « Mon film » (au début de la période). Possibilité de **changer le format pour un seul export**, avec un avertissement : les secondes ont été choisies pour le format habituel, certaines risquent d'être mal cadrées.
- **Qualité** : 720p, 1080p ou 4K ; H.264 ou H.265.
- **Textes** : date et/ou légende, avec position, police, taille, couleur et format de date.
- **Son** : sans musique, on entend le son de chaque vidéo.
- **Musique** :
  - volume réglable, fondu d'entrée et de sortie réglables ou désactivés ;
  - **le son passe devant, séquence par séquence** : sur une séquence marquée, la musique baisse doucement et le son de la vidéo passe devant (rires, blague…).
- **Aperçu** avant de lancer le montage.
- **Localisation GPS** retirée des exports.

### Synchronisation (option)
- **Automatique en arrière-plan, uniquement sur les Wi-Fi choisis** (la maison). Elle se réveille, regarde s'il y a quelque chose à envoyer, envoie, puis se rendort. Consommation de batterie minimale.
- **Choix de ce qui est gardé sur le téléphone** : tout, ou seulement les derniers mois (le reste est sur le stockage choisi).
- **Destinations, dans cet ordre de développement** :
  1. le **serveur Docker** « Une seconde » (API déjà prête) ;
  2. un **NAS ou cloud en WebDAV** (Synology, Nextcloud, kDrive…) ;
  3. un **dossier du téléphone**, à synchroniser avec une autre appli (Syncthing, FolderSync, Autosync pour Google Drive…) ;
  4. **Google Drive**, avec une connexion par le navigateur (fonctionne sans les services Google) et un accès limité au seul dossier de l'appli.
- **Garanties** : vérification de chaque copie, aucune suppression sans corbeille, conflits réglés sans rien perdre.
- **Choix « quoi sauvegarder »**, proposé au moment de choisir la destination (surtout pour Google Drive), avec ce texte :

  > **Que veux-tu sauvegarder ?**
  >
  > **🎞️ Seulement mes secondes** *(recommandé si tes vidéos sont déjà sauvegardées par Google Photos ou une autre appli)*
  > Très léger : environ 1 à 2 Mo par jour, soit moins d'1 Go par an.
  > Tu peux toujours retoucher le cadrage, la rotation, le son et la légende. Pour choisir un autre moment d'une vidéo, il suffit de la reprendre depuis ta galerie ou Google Photos.
  >
  > **📼 Mes secondes et les vidéos entières**
  > Tout reste modifiable directement dans l'appli, même si tu supprimes la vidéo de ton téléphone : tu peux rouvrir n'importe quel jour et choisir un autre moment.
  > Mais ça prend beaucoup plus de place : une vidéo de téléphone pèse souvent plusieurs dizaines de Mo, de quoi remplir vite les 15 Go gratuits de Google Drive (partagés avec Gmail et Google Photos).
  >
  > *Tu pourras changer d'avis à tout moment dans les réglages. Ça s'applique aux vidéos ajoutées ensuite.*

  - Par défaut : « Seulement mes secondes ».
  - Même choix et même logique que l'option « Conserver aussi la vidéo entière » du serveur Docker.
  - Afficher l'espace utilisé par l'appli dans la destination (et, pour Google Drive, l'espace libre du compte si l'API le permet).

### Projets vidéo (à faire : web app puis Android)
- Un **projet** = un film en cours, avec sa **période** : par défaut **l'année civile** en cours ; au choix un été, des vacances, une naissance (« les 100 premiers jours »), un voyage, ou des dates libres.
- Chaque projet garde ses propres réglages « Mon film » (durée, format, adaptation) et son export.
- Un même jour peut servir à plusieurs projets (une seule seconde par jour, partagée) : le projet « Vacances en Bretagne » reprend les jours de l'année qui tombent dans ses dates. Pas de double stockage.
- Le guide de démarrage crée le premier projet : « Année 2027 » par défaut, avec un lien « Autre période… ».
- **L'anneau du logo suit le projet** : les 12 segments montrent la part de la période déjà filmée (ex. 45 jours filmés sur 92 → 6 segments). Utilisé dans l'appli (en-tête, liste des projets) et sur le **widget** Android.
- Icône de l'appli sur l'écran d'accueil : Android ne permet pas de la mettre à jour librement. Possible seulement en changeant d'« alias » d'icône (13 versions dans l'appli), ce qui peut faire disparaître le raccourci ou fermer l'appli sur certains téléphones → **option désactivée par défaut**, le widget reste la façon recommandée.
- Fichiers : 13 états prêts dans le kit d'identité (`2-android/progression`).

### Guide de premier lancement (appli Android)
Mêmes étapes que la web app (bienvenue, durée, format, « rien n'est gravé dans le marbre »), avec une étape en plus, **« Où garder tes secondes ? »** :

> **Où garder tes secondes ?**
>
> **📱 Seulement sur ce téléphone**
> Rien à configurer, tout marche sans Internet.
> ⚠️ Si ton téléphone est perdu, volé ou cassé, toutes tes secondes disparaissent avec lui.
>
> **☁️ Google Drive** *(le plus simple pour être à l'abri)*
> Une copie de tes secondes part automatiquement dans ton Google Drive, en Wi-Fi. L'appli n'a accès qu'à son propre dossier, jamais au reste de ton Drive.
> → enchaîne sur le choix « Seulement mes secondes / vidéos entières » (voir Synchronisation).
>
> **🖥️ Mon propre serveur** *(pour celles et ceux qui ont un NAS ou un serveur maison)*
> Tes secondes restent chez toi, sur ton serveur « Une seconde » (Docker) ou ton NAS (WebDAV). Tu scannes un QR code et c'est parti.
> Pas encore de serveur ? [Voir comment l'installer](lien vers le README du dépôt GitHub)
>
> *Tu pourras changer de choix à tout moment dans les réglages, sans rien perdre.*

- Aucune option présélectionnée : la personne choisit. « Passer » = seulement sur ce téléphone, avec le rappel du risque.
- Si « seulement sur ce téléphone » : petit rappel discret dans les réglages (pas de relance insistante).
- Le lien « Voir comment l'installer » ouvre la page GitHub du projet (README : installation Docker pas à pas).

### Soutenir le projet (dons)
- Dons **facultatifs et jamais insistants** : l'appli reste entièrement gratuite, sans fonction réservée aux donateurs (esprit F-Droid).
- Emplacements :
  - une carte **« 💛 Soutenir le projet »** en bas des réglages (appli Android et web app) ;
  - une ligne discrète à la fin du guide de démarrage ;
  - au plus une fois, un petit message après un palier important (ex. 100 jours d'affilée), qu'on peut fermer définitivement ;
  - sur GitHub (fichier `.github/FUNDING.yml`, bouton « Sponsor ») et sur F-Droid (champs `Liberapay` / `Donate` des métadonnées, affichés sur la fiche de l'appli).
- **Plateforme retenue : Ko-fi** — https://ko-fi.com/opensecond (dans `DONATE_URL` en haut de `app/static/app.js`, dans `.github/FUNDING.yml`, et à mettre dans le champ `Donate` des métadonnées F-Droid). Autres options écartées pour l'instant : **Liberapay** (association française à but non lucratif, sans commission, mis en avant par F-Droid), **GitHub Sponsors** (pas de commission pour les comptes personnels), **Ko-fi** (dons ponctuels simples).
- Texte proposé :

  > **💛 Soutenir le projet**
  > « Une seconde » est gratuite, sans publicité et sans collecte de données. Elle est développée sur du temps libre.
  > Si elle te plaît, un petit don aide à la faire vivre : corriger les bugs, ajouter des fonctions, la garder à jour sur les prochaines versions d'Android.
  > [Faire un don]   [Partager l'appli à un ami]
  > *Merci ! Même sans don, parler de l'appli autour de toi, ça aide beaucoup.*

### Serveur Docker (option)
- Stockage des vidéos de plusieurs personnes, sur invitation.
- Interface web pour monter ses films confortablement depuis un ordinateur.
- Stockage configurable : base en local, vidéos sur un NAS.
- Sauvegarde automatique chaque nuit, téléchargement de toutes ses secondes.
- Connexion des téléphones par QR code.
- Sécurité renforcée (voir le README).

## 4. Choix techniques

| Sujet | Choix | Pourquoi |
| --- | --- | --- |
| Appli | Android natif (Kotlin, Jetpack Compose) | Android uniquement pour l'instant, c'est le plus fiable et le plus économe en batterie |
| Montage sur le téléphone | Media3 Transformer (outils vidéo officiels Android) | Ne dépend d'aucune bibliothèque externe abandonnée |
| Tâches en arrière-plan | WorkManager | Système prévu par Android, se lance au bon moment et respecte la batterie |
| Widgets | Jetpack Glance | Outil officiel des widgets modernes |
| Services Google | **Aucune dépendance** aux services Play | Compatible GrapheneOS, LineageOS, /e/OS, et exigé par F-Droid |
| Versions | Android 10 et plus récent | Couvre presque tous les téléphones en service |
| Distribution | APK sur GitHub, puis F-Droid | Gratuit, sans compte Google |
| Construction de l'APK | Automatique sur GitHub (GitHub Actions) | Pas besoin d'outils de développement sur ton ordinateur |
| Serveur | Python + FFmpeg, en Docker | Déjà développé et testé |

## 5. Langues

Français, anglais, espagnol, portugais, allemand et italien dès le départ. Tous les textes sont séparés du code pour que des contributeurs ajoutent d'autres langues. L'arabe et l'hébreu (lecture de droite à gauche) viendront plus tard.

## 6. Vie privée et sécurité

- Les vidéos restent **chez l'utilisateur** : téléphone, et le stockage qu'il a choisi.
- Pas de chiffrement des vidéos : une clé perdue rendrait tout illisible. Ce choix est expliqué dans le README.
- Chacun peut **supprimer son compte et ses données** (RGPD).
- Serveur Docker : aucun identifiant par défaut, comptes sur invitation, protections contre les attaques courantes, conteneur durci.
- Taille maximale d'une vidéo envoyée : **500 Mo**.

## 7. Prévu plus tard (hors version 1)

- Plusieurs journaux par personne (enfant, animal, projet…).
- Journaux partagés à plusieurs, voir les secondes des autres.
- Lien de partage d'un film.
- E-mails d'invitation.
- Appli iPhone.
- **Nom : OpenSecond** — « One second a day. Yours forever. » Nom de code interne et dossier des journaux : « Une seconde » (inchangé, pour ne pas casser le format des fichiers).
- **Logo** : anneau de 12 segments (bobine + cadran) avec « 1s » au centre ; nom en Space Grotesk (Open Regular + Second Bold), O classique. Fichiers et règles : `docs/identite/` et la charte PDF.
- **Couleurs (palette d'automne)** : fond blanc, orange #FF5A36 pour l'action, bleu ciel #8FCBEB en touches (sauvegarde, infos), bleu profond #1F6FA8 pour les liens, jaune #FFC94A pour les moments forts, encre #1D1E22.
- **Typographies** : Space Grotesk (titres, chiffres), Inter (textes). Toutes deux sous licence OFL.

## 8. Étapes

1. ✅ Web app en Docker (multi-utilisateur, sécurité, sauvegardes, API de synchronisation).
2. ✅ Format ouvert et cahier des charges (ce document).
3. ✅ Serveur Docker au format ouvert (conversion automatique des anciennes vidéos), réserve, photos, légendes, son mis en avant, fondus, rappels multiples, suppression de compte.
3 bis. ⬜ Web app : **projets vidéo sur une période** (prochaine étape), nouvelle identité ✅ (icône, nom, couleurs), langues (FR, EN, ES, PT, DE, IT), vue année, souvenirs. ✅ fait : guide de premier lancement (durée + format), thème clair/sombre, import de polices, cadrage à la main (glisser + zoom) et adaptation propre à chaque seconde, réouverture de l'éditeur depuis l'agenda (cadrage, moment si l'original est gardé, rotation, son, légende, changer la vidéo).
4. ⬜ Dépôt GitHub privé et construction automatique de l'APK.
5. ⬜ Appli Android, version 1 (sans synchronisation).
6. ⬜ Synchronisation : serveur Docker, WebDAV, dossier du téléphone, puis Google Drive.
7. ⬜ Tests (Anthony et sa compagne), puis publication (APK sur GitHub, F-Droid).

## 9. Questions encore ouvertes

- Nom, logo, couleurs (attente de la proposition d'Anthony).
- Google Drive : créer un projet Google Cloud et demander la validation (au moment de l'étape 6).
- Suivi après publication : projet perso partagé « tel quel », ou projet suivi (à décider plus tard).

## Suivi de l'appli Android

- **0.1** : agenda, caméra / galerie, choix de la seconde, légende.
- **0.2** : onglets Agenda / Film / Réglages, guide de démarrage (durée, format, sauvegarde), rappel, vidéos de la galerie prises le jour choisi, pastille « contenu dans la galerie », copie des vidéos filmées dans la galerie, export du film.
- **0.3** :
  - agenda en défilement vertical (mois en cours en bas, on remonte dans le temps) ;
  - flamme animée (lueur, pulsation, balancement) comme sur la web app ;
  - éditeur : bande d'images, cadrage au doigt (glisser / pincer), rotation, adaptation par seconde, interrupteurs lisibles ;
  - « Modifier » un jour : rechoisir le moment depuis la vidéo d'origine (lien vers la galerie, pas de copie de la vidéo entière en local) ;
  - film : aperçu lancé à la demande, période personnalisée, texte (date / légende, position, police importée), musique (volume, musique seule), cadrage à la main appliqué au montage ;
  - rappels : 0 à 2 « surprise » à une heure au hasard (sur le vif), notification de fin de journée « ta flamme va s’éteindre », heures fixes ;
  - import de polices ;
  - stockage au choix : Documents/OpenSecond (visible dans l'explorateur de fichiers) ou dossier privé.
- **0.4** :
  - caméra intégrée (vidéo et photo) avec le cadre du film affiché au tournage, rangée dans DCIM/OpenSecond ;
  - bande d'images qui s'affiche au fur et à mesure (3 lectures en parallèle, cache) ;
  - agenda plus fluide (chargement unique, miniatures gardées en mémoire), carte de la série encadrée ;
  - flamme dessinée (identique sur Android et la web app) ;
  - fenêtre du jour avec onglets Vidéos / Photos ;
  - adaptation : zoom, fond noir ou fond flouté ;
  - film : mouvement des photos (zoom lent, défilement), fondus de la musique, baisse de la musique sur les secondes au son mis en avant ;
  - « Notifications » au lieu de « Rappels » ;
  - stockage unique dans Documents/OpenSecond (déplacement automatique depuis l'ancien dossier privé).
- **À venir** : widgets, projets sur une période, synchronisation (serveur, WebDAV, Google Drive), traductions.

### À reporter dans la web app
- Agenda en défilement vertical des mois (comme sur Android).
