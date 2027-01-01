# OpenSecond — serveur Docker (facultatif)

[🇬🇧 English summary](#english) · [← Retour au projet](../README.fr.md)

Le serveur est une **option** de l'appli Android OpenSecond : un espace de sauvegarde chez toi (serveur, NAS, mini-PC) et une **web app** pour monter tes films confortablement depuis un ordinateur. L'appli Android fonctionne très bien sans lui.

Un journal vidéo **auto-hébergé** : une seconde (ou 1,5 / 2 / 3 s) par jour, un agenda, des flammes 🔥 pour la série, des alertes, et des films de ton année dans le format que tu veux. Tes vidéos restent chez toi, sur ton serveur ou ton NAS.

Pensé pour tourner **à la maison**, sans exposer le serveur sur Internet, et pour être utilisable par des gens qui ne sont pas à l'aise avec l'informatique.

## Fonctions

- **Agenda** : miniature de chaque jour, coche verte quand la séquence est bien sur le serveur.
- **Motivation** : série en cours 🔥, record, paliers (3, 7, 14, 30… 365 jours), bandeau « série en danger ».
- **Une seconde par jour** : bouton caméra pour filmer tout de suite, ou toucher un jour pour choisir une vidéo ou une photo de la galerie. Une nouvelle seconde remplace l'ancienne (qui reste 30 jours dans la corbeille).
- **Ajout** : aperçu au format du film, bande d'images pour choisir le moment, rotation, « son mis en avant », légende.
- **Mon film** : durée des secondes et format du film réglés une fois pour toutes, avec la possibilité de changer de format à une date donnée (« à partir du 1er janvier, portrait »).
- **Export** à tout moment, avec **aperçu en direct** :
  - période : année, mois ou dates libres ;
  - format : paysage 16:9, portrait 9:16 (Reels, TikTok, Stories), carré 1:1, vertical 4:5 ;
  - qualité : 720p, 1080p ou 4K, en H.264 ou H.265 ;
  - fond flouté, recadrage ou bandes noires ;
  - texte : date, légende ou les deux, avec position, police, taille, couleur et format au choix ;
  - photos avec léger zoom animé ;
  - musique : importée, mixée avec le son des vidéos ou seule, fondus réglables, et **la musique baisse sur les séquences au son mis en avant** (un rire, une blague…).
- **Multi-utilisateur** : comptes créés **sur invitation** (lien à usage unique), rôles utilisateur et administrateur, administration dans l'appli.
- **Sauvegarde automatique** chaque nuit, avec son état visible dans l'appli. Chacun peut aussi télécharger toutes ses secondes en `.zip`.
- **Téléphones connectés** par QR code, pour la future appli Android (hors ligne, synchronisation à la maison, voir [`docs/API-SYNCHRO.md`](../docs/API-SYNCHRO.md)).
- **Alertes** facultatives via [ntfy](https://ntfy.sh), autant que tu veux par jour, seulement si la seconde du jour manque.
- **Format ouvert** : tes secondes sont rangées en dossiers par année et fichiers par date (voir [`docs/FORMAT-JOURNAL.md`](../docs/FORMAT-JOURNAL.md)), lisibles sans l'appli, faciles à synchroniser.

## Installation

Il te faut un serveur (Linux, NAS, mini-PC…) avec Docker.

```bash
git clone https://github.com/Lunenovaura/opensecond && cd opensecond/server
# adapte docker-compose.yml (volumes, LOCAL_URL), puis :
docker compose up -d --build
docker compose logs une-seconde | grep -A1 "PREMIÈRE"   # le code d'installation
```

Ouvre `http://IP-du-serveur:8095`, saisis le code d'installation et crée le compte administrateur. Tu inviteras ensuite les autres personnes depuis **Réglages > Administration**.

> Sans assistant : `ADMIN_USER` et `ADMIN_PASSWORD` dans le compose créent l'administrateur au premier démarrage.

## Où sont stockés les fichiers

Trois volumes indépendants, à placer où tu veux :

| Volume | Contenu | Où le mettre |
| --- | --- | --- |
| `/data` | base de données, réglages, polices, fichiers temporaires | **disque local du serveur** (SQLite ne supporte pas bien les partages réseau) |
| `/media` | le journal de chaque utilisateur (`/media/<utilisateur>/Une seconde/`) : secondes, réserve, originaux, musiques, exports | local **ou** partage NAS (SMB/NFS) monté sur le serveur |
| `/backups` | sauvegardes | un **autre disque** que `/media` |

Exemple : appli sur un mini-PC, vidéos et sauvegardes sur le NAS :

```yaml
    volumes:
      - /opt/une-seconde:/data
      - /mnt/nas/videos/une-seconde:/media
      - /mnt/nas/sauvegardes/une-seconde:/backups
```

Si `/media` est sur un NAS, règle `PUID` et `PGID` sur le propriétaire des fichiers du partage. Au démarrage, l'appli vérifie qu'elle peut écrire et affiche un message clair sinon.

## Sauvegarde et restauration

Chaque nuit (`BACKUP_TIME`, 03:30 par défaut), l'appli :

1. fait une copie cohérente de la base, la vérifie, et garde les `BACKUP_KEEP` dernières (14 par défaut) ;
2. copie les nouveaux fichiers des journaux (secondes, réserve, originaux, musiques) et les polices. Rien n'est jamais effacé dans la sauvegarde, sauf quand un compte est supprimé.

Les éléments supprimés dans l'appli passent d'abord **30 jours dans la corbeille** du journal (`Une seconde/corbeille/`).

Les exports ne sont pas sauvegardés par défaut, puisqu'on peut les refaire. Pour les inclure : `BACKUP_FILMS=1`. L'état de la dernière sauvegarde est affiché à tous les utilisateurs dans les Réglages, avec le détail et un bouton « Sauvegarder maintenant » pour l'administrateur.

**Restaurer** :

```bash
docker compose down
cp sauvegardes/base/db-AAAAMMJJ-HHMMSS.sqlite donnees/db.sqlite
cp sauvegardes/base/secret donnees/.secret
rsync -a sauvegardes/medias/ medias/
docker compose up -d
```

> Pense aussi à une copie **hors de chez toi** du dossier de sauvegarde (Backblaze, Hyper Backup, rclone…) pour une vraie règle 3-2-1.

## Utilisation sur le téléphone

- **À la maison** : ouvre `http://IP-du-serveur:8095` dans le navigateur, puis « Ajouter à l'écran d'accueil ».
- **Hors de chez toi** : la future appli Android gardera les vidéos sur le téléphone et se synchronisera en rentrant. En attendant, tu peux filmer avec l'appareil photo et ajouter la vidéo plus tard en choisissant le bon jour : l'appli accepte les jours passés.

> Une web app ne peut pas fonctionner hors ligne sur une adresse locale en `http://` : Android l'exige en HTTPS. C'est pour ça que le mode hors ligne arrivera avec l'appli Android.

## Sécurité

- **Aucun identifiant par défaut.** Le premier compte se crée avec un code à usage unique affiché dans les logs.
- **Comptes et mots de passe** : uniquement sur invitation ; mots de passe chiffrés (scrypt, 10 caractères minimum) ; blocage de 15 minutes après 5 échecs.
- **Administration** réservée au rôle administrateur, vérifié côté serveur. Pas de page `/admin` cachée, pas de documentation d'API publique.
- **Protection par défaut** : toutes les routes `/api` et `/media` exigent une session ou un jeton d'appareil valide.
- **Cloisonnement** : chacun ne voit que ses propres données.
- **Fichiers vérifiés** d'après leur contenu (les fichiers piégés sont refusés) ; protections CSRF et XSS, CSP stricte.
- **Conteneur durci** : pas de root, système en lecture seule, capacités retirées.

N'ouvre pas le port sur ta box. Pour un accès depuis l'extérieur, préfère Tailscale ou un tunnel Cloudflare protégé par Cloudflare Access.

## Variables du compose

| Variable | Rôle | Défaut |
| --- | --- | --- |
| `PUID` / `PGID` | propriétaire des fichiers créés | 1000 |
| `LOCAL_URL` | adresse sur le réseau de la maison (QR code des téléphones) | adresse utilisée dans le navigateur |
| `APP_URL` | adresse publique éventuelle (lien des alertes) | vide |
| `BACKUP_DIR` / `BACKUP_TIME` / `BACKUP_KEEP` | sauvegarde automatique | `/backups`, 03:30, 14 |
| `BACKUP_MEDIA` / `BACKUP_FILMS` | inclure les vidéos / les exports | 1 / 0 |
| `MAX_VIDEO_MB` / `MAX_MUSIC_MB` | taille maximale d'un envoi | 500 / 100 |
| `TRUSTED_PROXIES` | reverse proxy autorisé à transmettre l'IP des visiteurs | 127.0.0.1 |
| `ALLOW_PRIVATE_NTFY` | autoriser un serveur ntfy sur le réseau local | 0 |
| `ADMIN_USER` / `ADMIN_PASSWORD` | créer l'administrateur sans assistant | vide |

## Polices personnalisées

Dans **Réglages → Polices**, bouton « Importer une police » (.ttf ou .otf, 20 Mo max, le fichier est vérifié). Les polices sont partagées entre les comptes, apparaissent avec une ★ dans l'export, et seul un administrateur peut les supprimer. On peut aussi les déposer directement dans `donnees/fonts/`.

## Tester sans Docker (Windows, macOS, Linux)

Installe Python 3.12 et FFmpeg, puis :

```bash
python -m venv .venv
.venv/bin/pip install -r requirements.txt          # Windows : .venv\Scripts\pip
DATA_DIR=./donnees MEDIA_DIR=./medias .venv/bin/uvicorn main:app --app-dir app --host 0.0.0.0 --port 8095
```

Sous Windows (PowerShell) : `$env:DATA_DIR="donnees"; $env:MEDIA_DIR="medias"`, puis `.venv\Scripts\uvicorn main:app --app-dir app --host 0.0.0.0 --port 8095`.


## Licence

AGPL-3.0-or-later — voir [`LICENSE`](../LICENSE). Logo et charte : [`docs/identite/`](../docs/identite/).

---

## English

The optional **OpenSecond server**: a home backup space and a **web app** to edit your films from a computer. Multi-user (invite-only accounts), nightly backups, open file format, security-hardened container, designed to stay on your home network (never exposed to the Internet).

```bash
git clone https://github.com/Lunenovaura/opensecond && cd opensecond/server
docker compose up -d --build
docker compose logs une-seconde | grep -A1 "PREMIÈRE"   # one-time setup code
```

Then open `http://SERVER-IP:8095`. The web app interface is in French for now; English is on the way.
