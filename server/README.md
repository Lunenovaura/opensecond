# OpenSecond — Docker server (optional)

**English** · [Français](README.fr.md) · [← Back to the project](../README.md)

The server is an **option** of the OpenSecond Android app: a backup space at home (server, NAS, mini-PC) for the whole family. The Android app works perfectly well without it: it can also back up to Google Drive or a WebDAV NAS.

Designed to run **at home**, without exposing the server to the Internet, and to be usable by people who aren't comfortable with computers.

## What it does

- **Phone backup**: each connected phone sends its seconds, captions, projects and settings automatically (Wi-Fi only if you like). On a new phone, one tap restores everything.
- **Connect a phone in seconds**: scan the QR code shown in the web app, or type the pairing code below it.
- **A light web app** to check from a computer that everything is there: calendar of each project with the thumbnail of each day, read-only day viewer with the caption, state of the phone backups.
- **Several people, one server**: invite-only accounts, user and administrator roles. Everyone only sees their own journal.
- **Fonts**: fonts imported on the phone are kept on the server too; you can also add .ttf / .otf files from the web app.
- **Nightly backup** of the server itself, with its status visible in the web app. Everyone can also download all their seconds as a `.zip`.
- **Open format**: seconds are stored in folders by year and files by date (see [`docs/FORMAT-JOURNAL.md`](../docs/FORMAT-JOURNAL.md)), readable without the app.

The web app interface is in French for now.

## Installation

You need a server (Linux, NAS, mini-PC…) with Docker.

```bash
git clone https://github.com/Lunenovaura/opensecond && cd opensecond/server
# adjust docker-compose.yml (volumes, LOCAL_URL), then:
docker compose up -d --build
docker compose logs une-seconde | grep -A1 "PREMIÈRE"   # the one-time setup code
```

Open `http://SERVER-IP:8095`, enter the setup code and create the administrator account. You then invite the other people from **Settings > Administration**.

> Without the wizard: `ADMIN_USER` and `ADMIN_PASSWORD` in the compose file create the administrator on first start.

Then, on each phone: **OpenSecond → Settings → Backup → Where to back up? → My server (Docker)**, and scan the QR code shown in the web app (**Settings → Connected phones**).

## Where files are stored

Three independent volumes, to put wherever you like:

| Volume | Content | Where to put it |
| --- | --- | --- |
| `/data` | database, settings, fonts, temporary files | **local disk of the server** (SQLite doesn't handle network shares well) |
| `/media` | each user's journal (`/media/<user>/Une seconde/`): seconds, originals, music | local **or** NAS share (SMB/NFS) mounted on the server |
| `/backups` | backups | a **different disk** from `/media` |

Example: app on a mini-PC, videos and backups on the NAS:

```yaml
    volumes:
      - /opt/opensecond:/data
      - /mnt/nas/videos/opensecond:/media
      - /mnt/nas/backups/opensecond:/backups
```

If `/media` is on a NAS, set `PUID` and `PGID` to the owner of the share's files. At startup, the app checks that it can write and shows a clear message if not.

## Backup and restore

Every night (`BACKUP_TIME`, 03:30 by default), the server:

1. makes a consistent copy of the database, checks it, and keeps the last `BACKUP_KEEP` (14 by default);
2. copies the new journal files (seconds, originals, music) and the fonts. Nothing is ever deleted from the backup, except when an account is deleted.

Items deleted in the app first spend **30 days in the journal's bin** (`Une seconde/corbeille/`). The status of the last backup is shown to all users in the Settings, with the details and a "Back up now" button for the administrator.

**Restore**:

```bash
docker compose down
cp sauvegardes/base/db-YYYYMMDD-HHMMSS.sqlite donnees/db.sqlite
cp sauvegardes/base/secret donnees/.secret
rsync -a sauvegardes/medias/ medias/
docker compose up -d
```

> Also keep a copy of the backup folder **outside your home** (Backblaze, Hyper Backup, rclone…) for a real 3-2-1 rule.

## Security

- **No default credentials.** The first account is created with a one-time code shown in the logs.
- **Accounts and passwords**: invite-only; hashed passwords (scrypt, 10 characters minimum); 15-minute lockout after 5 failures.
- **Administration** restricted to the administrator role, checked server-side, and only with a browser session (a phone's token can never reach it). No hidden `/admin` page, no public API documentation.
- **Protected by default**: every `/api` and `/media` route requires a valid session or device token.
- **Isolation**: everyone only sees their own data.
- **Files checked** by their content (booby-trapped files are rejected); CSRF and XSS protection, strict CSP.
- **Hardened container**: no root, read-only system, capabilities dropped.

Don't open the port on your router. For access from outside, prefer Tailscale or a Cloudflare tunnel protected by Cloudflare Access.

## Compose variables

| Variable | Role | Default |
| --- | --- | --- |
| `PUID` / `PGID` | owner of the files created | 1000 |
| `LOCAL_URL` | address on the home network (in the phones' QR code) | address used in the browser |
| `APP_URL` | public address, if any (invitation links) | empty |
| `BACKUP_DIR` / `BACKUP_TIME` / `BACKUP_KEEP` | nightly backup (empty `BACKUP_DIR` = off) | `/backups`, 03:30, 14 |
| `BACKUP_MEDIA` / `BACKUP_FILMS` | include the videos / the exports | 1 / 0 |
| `MAX_VIDEO_MB` / `MAX_MUSIC_MB` | maximum size of an upload | 500 / 100 |
| `TRUSTED_PROXIES` | reverse proxy allowed to pass on the visitors' IP | 127.0.0.1 |
| `ADMIN_USER` / `ADMIN_PASSWORD` | create the administrator without the wizard | empty |

## Try it without Docker (Windows, macOS, Linux)

Install Python 3.12 and FFmpeg, then:

```bash
python -m venv .venv
.venv/bin/pip install -r requirements.txt          # Windows: .venv\Scripts\pip
DATA_DIR=./donnees MEDIA_DIR=./medias .venv/bin/uvicorn main:app --app-dir app --host 0.0.0.0 --port 8095
```

On Windows (PowerShell): `$env:DATA_DIR="donnees"; $env:MEDIA_DIR="medias"`, then `.venv\Scripts\uvicorn main:app --app-dir app --host 0.0.0.0 --port 8095`.

## Licence

AGPL-3.0-or-later — see [`LICENSE`](../LICENSE). Logo and brand guidelines: [`docs/identite/`](../docs/identite/).
