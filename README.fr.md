<p align="center">
  <img src="docs/identite/banniere-github-1280x640.png" alt="OpenSecond — One second a day. Yours forever." width="720">
</p>

<p align="center">
  <a href="README.md">English</a> · <b>Français</b>
</p>

# OpenSecond

**Filme une seconde de ta journée, chaque jour, et regarde ton année comme un film.**

OpenSecond est une appli Android libre et gratuite de journal vidéo « une seconde par jour ». Garde une seconde par jour, une vidéo ou une photo, et OpenSecond en fait le film de ton année, de ton été, d'un voyage ou de la première année de ton enfant.

Pas de compte, pas de pub, pas de pistage, pas besoin des services Google. Tes souvenirs restent **sur ton téléphone**, dans un format ouvert lisible sans l'appli, et tu choisis où ils sont sauvegardés.

<p align="center">
  <a href="https://github.com/Lunenovaura/opensecond/releases/latest/download/OpenSecond.apk"><img src="docs/boutons/telecharger-fr.svg" alt="Télécharger OpenSecond pour Android" width="460"></a>
</p>

<p align="center">
  Ouvre cette page **sur ton téléphone Android** et touche le bouton.<br>
  <a href="https://lunenovaura.github.io/opensecond/">Découvrir le site</a> · <a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/Lunenovaura/opensecond">Mises à jour automatiques avec Obtainium</a>
</p>

💛 Ça te plaît ? [Soutiens le projet sur Ko-fi](https://ko-fi.com/opensecond)

## Fonctions

**Filmer**
- 🎥 **Caméra intégrée** cadrée au format de ton film, ou choix d'une vidéo ou d'une photo de la galerie (elle te montre ce que tu as pris ce jour-là, vidéos et photos)
- ✂️ **Éditeur avec bande d'images** : le moment exact, le cadrage au doigt (glisser, pincer), la rotation, l'image entière sur fond noir ou **fond flouté**
- 🖼️ **Photos** avec un zoom lent ou un défilement
- 🔊 **Son mis en avant** sur une seconde (un rire, une blague…) : la musique baisse dessous
- Séquences de 1, 1,5, 2, 3 secondes… ou personnalisées, jusqu'à 10 s

**Projets**
- 🎯 **Projets vidéo sur la période de ton choix** : une année (par défaut), un mois, un été, une naissance, tes dates
- 🎨 Chaque projet a **sa couleur** et ses réglages de film ; on passe de l'un à l'autre en faisant glisser la carte de l'agenda
- 🔥 **Séries**, records, et l'anneau de 12 segments qui se remplit au fil du projet
- 🏁 Les projets terminés restent dans l'historique, avec la mosaïque de leurs secondes ; OpenSecond propose d'enchaîner (mois, trimestre ou année suivants)

**Film**
- 🎬 **Export sur le téléphone** en 16:9, 9:16, 1:1 ou 4:5, jusqu'à 1080p
- Date et/ou légende sur les images, avec tes polices importées
- 🎵 Ta musique, avec fondus, réglage des volumes et mode « musique seule »

**Au quotidien**
- 🗓️ **Agenda à ta façon** : le calendrier classique sur 7 colonnes, ou de grandes miniatures de 6 à 1 colonne pour bien voir tes secondes
- 🔔 Notifications : **surprise** à une heure au hasard, fin de journée « ta flamme va s'éteindre », heures fixes — seulement les jours où ta seconde manque
- 🧩 **Widget** d'écran d'accueil : ta flamme et l'anneau du projet, un bouton ＋ pour filmer, puis la seconde du jour une fois faite
- Icône de l'appli qui se remplit avec ton projet (option)
- 🌍 6 langues : français, anglais, espagnol, portugais, allemand, italien
- Thème clair et sombre, icône thématique sur Android 13+

**Sauvegarde et vie privée**
- 💾 Sauvegarde sur **Google Drive** (sans les services Google Play ; OpenSecond ne voit que son propre dossier), sur **ton serveur OpenSecond** (Docker) ou sur un **NAS en WebDAV** (Synology, QNAP, Nextcloud…)
- Par projet : **seulement les secondes** (très léger) ou **aussi les vidéos entières** ; et le choix de ce que deviennent les projets terminés
- ♻️ **Restauration complète** sur un nouveau téléphone : secondes, légendes, cadrages, projets, réglages et polices
- 🔒 Tout reste sur le téléphone par défaut ; l'appli ne contacte que les adresses que tu as configurées
- 📂 **Format ouvert** : un dossier par année, un fichier par jour — [il est documenté ici](docs/FORMAT-JOURNAL.md)

## Télécharger

OpenSecond est disponible pour Android 10 et plus récent.

**Installer en 3 étapes, sans rien connaître à GitHub :**
1. Sur ton téléphone, touche [**Télécharger OpenSecond.apk**](https://github.com/Lunenovaura/opensecond/releases/latest/download/OpenSecond.apk) (environ 7 Mo).
2. Ouvre le fichier téléchargé. Si Android le demande, autorise ton navigateur à installer des applis (« Sources inconnues »).
3. Touche **Installer**. Pour les mises à jour, refais la même chose : la nouvelle version s'installe par-dessus, sans rien perdre.
- **Mises à jour automatiques avec [Obtainium](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/Lunenovaura/opensecond)** : touche le lien depuis ton téléphone (avec Obtainium installé), ou ajoute `https://github.com/Lunenovaura/opensecond` dans Obtainium. Les nouvelles versions publiques arrivent alors toutes seules.
- Google Play et F-Droid : prévus plus tard.

## En option : ton propre serveur de sauvegarde 🖥️

Pour ceux qui le souhaitent, OpenSecond a aussi un petit **serveur Docker** : un espace de sauvegarde à la maison pour toute la famille. On y connecte un téléphone en scannant un QR code ; une web app légère permet de vérifier son agenda et ses projets depuis un ordinateur. Il est conçu pour rester sur le réseau de la maison, jamais exposé sur Internet.

→ [Documentation du serveur](server/README.fr.md)

## Le projet

| Dossier | Contenu |
| --- | --- |
| [`android/`](android/) | L'appli Android (Kotlin, Jetpack Compose, Media3, CameraX) |
| [`server/`](server/) | Le serveur de sauvegarde Docker (en option) et sa web app (Python, FastAPI) |
| [`docs/`](docs/) | Format de fichiers ouvert, API de synchronisation, cahier des charges, charte graphique |

L'appli est construite automatiquement par GitHub Actions à chaque modification, sans Android Studio.

## Licence

[AGPL-3.0-or-later](LICENSE). Le nom, le logo et la charte graphique sont dans [`docs/identite/`](docs/identite/).
