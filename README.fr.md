<p align="center">
  <img src="docs/identite/banniere-github-1280x640.png" alt="OpenSecond — One second a day. Yours forever." width="720">
</p>

<p align="center">
  <a href="README.md">English</a> · <b>Français</b>
</p>

# OpenSecond

**Filme une seconde de ta journée, chaque jour, et regarde ton année comme un film.**

OpenSecond est une appli Android libre et gratuite pour tenir un journal vidéo « une seconde par jour ». Jour après jour, tu gardes une seconde d'une vidéo (ou une photo), et OpenSecond en fait le film de ton année, de ton été, de ton voyage ou des premiers mois de ton bébé.

Pas de compte, pas de pub, pas de pistage, aucun service Google nécessaire. Tes souvenirs restent **sur ton téléphone**, dans un format ouvert lisible sans l'appli, et c'est toi qui choisis où ils sont sauvegardés.

💛 L'appli te plaît ? [Soutiens le projet sur Ko-fi](https://ko-fi.com/opensecond)

## Fonctions

- 📅 **Agenda** de tes secondes, avec miniatures, ta série 🔥 et ton record
- 🎥 **Filme tout de suite** ou **choisis dans ta galerie**, pour aujourd'hui ou n'importe quel jour passé
- ✂️ **Choisis la seconde exacte** avec un curseur, ajoute une légende
- 🖼️ Les **photos** sont acceptées aussi (avec un léger zoom dans le film)
- 🔒 **Privée par nature** : tout reste sur le téléphone, la position GPS est retirée de tes secondes
- 🎨 Thème clair et sombre, icône « à thème » monochrome sur Android 13 et plus
- 📂 **Format ouvert** : un dossier par année, un fichier par jour ([format documenté](docs/FORMAT-JOURNAL.md))

### Bientôt

- Des **projets vidéo** sur n'importe quelle période : une année complète (par défaut), un été, un voyage, une naissance…
- L'**export du film** sur le téléphone : 16:9, 9:16, 1:1, 4:5, musique, date et légende incrustées
- Des **sauvegardes** au choix, uniquement en Wi-Fi :
  - sur ton **Google Drive** (fonctionne sans les services Google Play),
  - sur **ton propre serveur** (le serveur OpenSecond facultatif, ou un NAS en WebDAV),
  - ou dans un dossier du téléphone synchronisé par une autre appli (Syncthing, FolderSync…)
- Widgets, rappels, appli en anglais et dans d'autres langues
- Publication sur **F-Droid**

## Télécharger

OpenSecond est en test (version 0.1).

- **APK de test** : ouvre l'[onglet Actions](../../actions/workflows/android.yml), choisis la dernière construction réussie et télécharge **OpenSecond-test-apk**. Décompresse-le et installe le `.apk` sur ton téléphone (Android 10 ou plus). Les nouvelles versions de test s'installent par-dessus l'ancienne.
- F-Droid et les versions GitHub : à partir de la version 1.0.

## En option : ton propre serveur 🖥️

Pour celles et ceux qui le souhaitent, OpenSecond propose aussi un petit **serveur Docker** : un espace de sauvegarde à la maison pour plusieurs personnes (comptes sur invitation) et une **web app** pour monter et exporter tes films depuis un ordinateur. Il est conçu pour rester sur ton réseau local, sans être exposé sur Internet.

→ [Documentation du serveur](server/README.md)

## Le projet

| Dossier | Contenu |
| --- | --- |
| [`android/`](android/) | L'appli Android (Kotlin, Jetpack Compose, Media3) |
| [`server/`](server/) | Le serveur Docker et la web app, facultatifs (Python, FastAPI, FFmpeg) |
| [`docs/`](docs/) | Format des fichiers, API de synchronisation, cahier des charges, charte graphique |

L'appli est construite automatiquement par GitHub Actions à chaque modification : pas besoin d'Android Studio.

## Licence

[AGPL-3.0-or-later](LICENSE). Le nom, le logo et la charte graphique sont dans [`docs/identite/`](docs/identite/).
