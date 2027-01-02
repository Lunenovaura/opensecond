# OpenSecond — serveur Docker (facultatif)

[English](README.md) · **Français** · [← Retour au projet](../README.fr.md)

Le serveur est une **option** de l'appli Android OpenSecond : un espace de sauvegarde à la maison (serveur, NAS, mini-PC) pour toute la famille. L'appli Android fonctionne très bien sans lui : elle peut aussi sauvegarder sur Google Drive ou sur un NAS en WebDAV.

Pensé pour tourner **à la maison**, sans exposer le serveur sur Internet, et pour être utilisable par des gens qui ne sont pas à l'aise avec l'informatique.

## Ce qu'il fait

- **Sauvegarde des téléphones** : chaque téléphone connecté envoie automatiquement ses secondes, légendes, projets et réglages (seulement en Wi-Fi si tu veux). Sur un nouveau téléphone, un seul bouton restaure tout.
- **Un téléphone se connecte en quelques secondes** : on scanne le QR code affiché dans la web app, ou on tape le code d'appairage écrit dessous.
- **Une web app légère** pour vérifier depuis un ordinateur que tout est bien là : l'agenda de chaque projet avec la miniature de chaque jour, la visionneuse d'un jour avec sa légende (en lecture seule), l'état de la sauvegarde des téléphones.
- **Plusieurs personnes, un seul serveur** : comptes créés uniquement sur invitation, rôles utilisateur et administrateur. Chacun ne voit que son propre journal.
- **Polices** : les polices importées sur le téléphone sont aussi gardées sur le serveur ; on peut en ajouter depuis la web app (.ttf ou .otf).
- **Sauvegarde de nuit** du serveur lui-même, avec son état visible dans la web app. Chacun peut aussi télécharger toutes ses secondes en `.zip`.
- **Format ouvert** : les secondes sont rangées en dossiers par année et fichiers par date (voir [`docs/FORMAT-JOURNAL.md`](../docs/FORMAT-JOURNAL.md)), lisibles sans l'appli.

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

Ensuite, sur chaque téléphone : **OpenSecond → Réglages → Sauvegarde → Où sauvegarder ? → Mon serveur (Docker)**, puis scanne le QR code affiché dans la web app (**Réglages → Téléphones connectés**).

## Où sont stockés les fichiers

Trois volumes indépendants, à placer où tu veux :

| Volume | Contenu | Où le mettre |
| --- | --- | --- |
| `/data` | base de données, réglages, polices, fichiers temporaires | **disque local du serveur** (SQLite ne supporte pas bien les partages réseau) |
| `/media` | le journal de chaque utilisateur (`/media/<utilisateur>/Une seconde/`) : secondes, originaux, musiques | local **ou** partage NAS (SMB/NFS) monté sur le serveur |
| `/backups` | sauvegardes | un **autre disque** que `/media` |

Exemple : appli sur un mini-PC, vidéos et sauvegardes sur le NAS :

```yaml
    volumes:
      - /opt/opensecond:/data
      - /mnt/nas/videos/opensecond:/media
      - /mnt/nas/sauvegardes/opensecond:/backups
```

Si `/media` est sur un NAS, règle `PUID` et `PGID` sur le propriétaire des fichiers du partage. Au démarrage, l'appli vérifie qu'elle peut écrire et affiche un message clair sinon.

## Sauvegarde et restauration

Chaque nuit (`BACKUP_TIME`, 03:30 par défaut), le serveur :

1. fait une copie cohérente de la base, la vérifie, et garde les `BACKUP_KEEP` dernières (14 par défaut) ;
2. copie les nouveaux fichiers des journaux (secondes, originaux, musiques) et les polices. Rien n'est jamais effacé dans la sauvegarde, sauf quand un compte est supprimé.

Les éléments supprimés passent d'abord **30 jours dans la corbeille** du journal (`Une seconde/corbeille/`). L'état de la dernière sauvegarde est affiché à tous les utilisateurs dans les Réglages, avec le détail et un bouton « Sauvegarder maintenant » pour l'administrateur.

**Restaurer** :

```bash
docker compose down
cp sauvegardes/base/db-AAAAMMJJ-HHMMSS.sqlite donnees/db.sqlite
cp sauvegardes/base/secret donnees/.secret
rsync -a sauvegardes/medias/ medias/
docker compose up -d
```

> Pense aussi à une copie **hors de chez toi** du dossier de sauvegarde (Backblaze, Hyper Backup, rclone…) pour une vraie règle 3-2-1.

## Sécurité

- **Aucun identifiant par défaut.** Le premier compte se crée avec un code à usage unique affiché dans les logs.
- **Comptes et mots de passe** : uniquement sur invitation ; mots de passe chiffrés (scrypt, 10 caractères minimum) ; blocage de 15 minutes après 5 échecs.
- **Administration** réservée au rôle administrateur, vérifiée côté serveur, et seulement avec une session de navigateur (le jeton d'un téléphone n'y donne jamais accès). Pas de page `/admin` cachée, pas de documentation d'API publique.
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
| `APP_URL` | adresse publique éventuelle (liens d'invitation) | vide |
| `BACKUP_DIR` / `BACKUP_TIME` / `BACKUP_KEEP` | sauvegarde de nuit (`BACKUP_DIR` vide = désactivée) | `/backups`, 03:30, 14 |
| `BACKUP_MEDIA` / `BACKUP_FILMS` | inclure les vidéos / les exports | 1 / 0 |
| `MAX_VIDEO_MB` / `MAX_MUSIC_MB` | taille maximale d'un envoi | 500 / 100 |
| `TRUSTED_PROXIES` | reverse proxy autorisé à transmettre l'IP des visiteurs | 127.0.0.1 |
| `ADMIN_USER` / `ADMIN_PASSWORD` | créer l'administrateur sans assistant | vide |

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
