"""Une seconde par jour — journal vidéo auto-hébergé.

Les clips sont stockés « bruts » (seconde choisie, rotation, son ou non).
Tout le rendu (format, résolution, dates, police, musique) se fait à l'export.
"""
import asyncio
import datetime as dt
import hashlib
import ipaddress
import math
import socket
import hmac
import json
import os
import queue
import secrets
import shutil
import sqlite3
import subprocess
import threading
import time
import urllib.parse
import urllib.request
import uuid
from collections import defaultdict, deque
from pathlib import Path
from zoneinfo import ZoneInfo

from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

# ---------------------------------------------------------------- configuration
# /data  : base de données, réglages, polices, fichiers temporaires -> disque LOCAL du serveur (SQLite n'aime pas le réseau)
# /media : vidéos, vidéos d'origine, musiques, exports             -> peut être un partage NAS (SMB/NFS)
DATA = Path(os.environ.get("DATA_DIR", "/data"))
MEDIA = Path(os.environ.get("MEDIA_DIR", "") or DATA)
BACKUP_DIR = Path(os.environ["BACKUP_DIR"]) if os.environ.get("BACKUP_DIR") else None
TMP, USER_FONTS = DATA / "tmp", DATA / "fonts"
JOURNAL_NAME = "Une seconde"  # dossier du journal de chaque utilisateur : /media/<utilisateur>/Une seconde/
LEGACY = {n: MEDIA / n for n in ("clips", "films", "music", "originaux")}  # ancienne organisation (avant le format ouvert)
RESERVED_NAMES = set(LEGACY) | {"tmp", "fonts", "admin", "api", "media"}
for d in (DATA, TMP, USER_FONTS, MEDIA):
    try:
        d.mkdir(parents=True, exist_ok=True)
        probe_file = d / ".ecriture-ok"
        probe_file.write_text("ok")
        probe_file.unlink()
    except OSError as e:
        raise SystemExit(f"Impossible d'écrire dans {d} : {e}. Vérifie le volume dans le compose "
                         "(droits du partage NAS, PUID/PGID).")

TZ = ZoneInfo(os.environ.get("TZ", "Europe/Paris"))
APP_URL = os.environ.get("APP_URL", "")
FONT_DIRS = [d for d in (Path("/usr/share/fonts"), Path(os.environ.get("WINDIR", "C:/Windows")) / "Fonts") if d.exists()]
FONT_DIRS.append(USER_FONTS)
STATIC = Path(__file__).parent / "static"
MASTER_MAX = 1920  # plus grand côté des clips stockés
MAX_VIDEO_MB = int(os.environ.get("MAX_VIDEO_MB", "500"))
MAX_MUSIC_MB = int(os.environ.get("MAX_MUSIC_MB", "100"))
ALLOW_PRIVATE_NTFY = os.environ.get("ALLOW_PRIVATE_NTFY", "0") == "1"
MAX_PENDING_EXPORTS = 3
LOCAL_URL = os.environ.get("LOCAL_URL", "").rstrip("/")  # adresse de l'appli sur le réseau de la maison
API_VERSION = 1


def _load_secret() -> bytes:
    if os.environ.get("SECRET_KEY"):
        return os.environ["SECRET_KEY"].encode()
    f = DATA / ".secret"
    if not f.exists():
        f.write_text(secrets.token_hex(32))
    try:
        os.chmod(f, 0o600)
    except OSError:
        pass
    return f.read_text().strip().encode()


SECRET = _load_secret()


# ---------------------------------------------------------------- mots de passe (scrypt)
MIN_PASSWORD = 10


def hash_password(pwd: str) -> str:
    salt = secrets.token_bytes(16)
    h = hashlib.scrypt(pwd.encode(), salt=salt, n=2 ** 15, r=8, p=1, maxmem=64 * 1024 * 1024, dklen=32)
    return f"scrypt$32768$8$1${salt.hex()}${h.hex()}"


def check_password(pwd: str, stored: str) -> bool:
    try:
        _, n, r, p_, salt, h = stored.split("$")
        got = hashlib.scrypt(pwd.encode(), salt=bytes.fromhex(salt), n=int(n), r=int(r), p=int(p_),
                             maxmem=64 * 1024 * 1024, dklen=32)
        return hmac.compare_digest(got.hex(), h)
    except (ValueError, TypeError):
        return False


DUMMY_HASH = hash_password(secrets.token_hex(16))  # temps de réponse identique si le compte n'existe pas


def validate_username(name: str) -> str:
    name = str(name or "").strip().lower()
    if not (3 <= len(name) <= 32) or not all(c.isascii() and (c.isalnum() or c in "-_") for c in name):
        raise HTTPException(400, "Identifiant : 3 à 32 caractères, lettres sans accent, chiffres, - ou _")
    if name in RESERVED_NAMES:
        raise HTTPException(400, "Cet identifiant est réservé, choisis-en un autre")
    return name


def validate_password(pwd: str, username: str = "") -> str:
    pwd = str(pwd or "")
    if len(pwd) < MIN_PASSWORD:
        raise HTTPException(400, f"Mot de passe trop court ({MIN_PASSWORD} caractères minimum)")
    if len(pwd) > 256:
        raise HTTPException(400, "Mot de passe trop long")
    if username and username in pwd.lower():
        raise HTTPException(400, "Le mot de passe ne doit pas contenir l'identifiant")
    return pwd

# ---------------------------------------------------------------- base de données
DB_PATH = DATA / "db.sqlite"


def db():
    con = sqlite3.connect(DB_PATH, timeout=30)
    con.row_factory = sqlite3.Row
    return con


with db() as con:
    con.executescript(
        """
        CREATE TABLE IF NOT EXISTS clips (
            user TEXT, day TEXT, created TEXT, duration REAL DEFAULT 1,
            size INTEGER DEFAULT 0, original TEXT DEFAULT '', original_size INTEGER DEFAULT 0,
            PRIMARY KEY (user, day));
        CREATE TABLE IF NOT EXISTS settings (
            user TEXT PRIMARY KEY, ntfy_url TEXT DEFAULT '', reminder_time TEXT DEFAULT '21:00',
            last_reminded TEXT DEFAULT '', clip_duration REAL DEFAULT 1, export_prefs TEXT DEFAULT '{}',
            keep_originals INTEGER DEFAULT 0, best_streak INTEGER DEFAULT 0, session_gen INTEGER DEFAULT 0);
        CREATE TABLE IF NOT EXISTS films (
            id TEXT PRIMARY KEY, user TEXT, label TEXT, status TEXT, params TEXT,
            progress INTEGER DEFAULT 0, total INTEGER DEFAULT 0, seconds REAL DEFAULT 0,
            created TEXT, error TEXT DEFAULT '');
        CREATE TABLE IF NOT EXISTS music (
            id TEXT PRIMARY KEY, user TEXT, name TEXT, file TEXT, duration REAL, created TEXT);
        CREATE TABLE IF NOT EXISTS users (
            username TEXT PRIMARY KEY, pw_hash TEXT NOT NULL, role TEXT NOT NULL DEFAULT 'user',
            disabled INTEGER DEFAULT 0, session_gen INTEGER DEFAULT 0, created TEXT, last_login TEXT DEFAULT '');
        CREATE TABLE IF NOT EXISTS devices (
            id TEXT PRIMARY KEY, user TEXT NOT NULL, name TEXT, token_hash TEXT UNIQUE NOT NULL,
            created TEXT, last_seen TEXT DEFAULT '');
        CREATE TABLE IF NOT EXISTS items (
            user TEXT, id TEXT, day TEXT, n INTEGER, file TEXT, kind TEXT, chosen INTEGER,
            duration REAL, sound INTEGER, forward INTEGER, sha256 TEXT, size INTEGER, created TEXT,
            shot_at TEXT, original TEXT, start REAL, rotation INTEGER, client_id TEXT,
            PRIMARY KEY (user, id));
        CREATE INDEX IF NOT EXISTS items_day ON items (user, day);
        CREATE TABLE IF NOT EXISTS days (
            user TEXT, day TEXT, caption TEXT DEFAULT '', modified TEXT, device TEXT DEFAULT '',
            PRIMARY KEY (user, day));
        CREATE TABLE IF NOT EXISTS deleted_clips (user TEXT, day TEXT, deleted TEXT, PRIMARY KEY (user, day));
        CREATE TABLE IF NOT EXISTS tokens (
            token_hash TEXT PRIMARY KEY, kind TEXT NOT NULL, role TEXT DEFAULT 'user', username TEXT DEFAULT '',
            created_by TEXT, created TEXT, expires INTEGER, used INTEGER DEFAULT 0, note TEXT DEFAULT '');
        """
    )
    # migrations : ajoute les colonnes apparues dans les nouvelles versions
    MIGRATIONS = {
        "clips": {"duration": "REAL DEFAULT 1", "size": "INTEGER DEFAULT 0", "original": "TEXT DEFAULT ''",
                  "original_size": "INTEGER DEFAULT 0", "client_id": "TEXT DEFAULT ''", "sha256": "TEXT DEFAULT ''"},
        "settings": {"clip_duration": "REAL DEFAULT 1", "export_prefs": "TEXT DEFAULT '{}'",
                     "keep_originals": "INTEGER DEFAULT 0", "best_streak": "INTEGER DEFAULT 0",
                     "session_gen": "INTEGER DEFAULT 0", "reminders": "TEXT DEFAULT '[\"21:00\"]'",
                     "film_formats": "TEXT DEFAULT ''", "onboarded": "INTEGER DEFAULT 0"},
        "items": {"crop": "TEXT DEFAULT ''", "fit": "TEXT DEFAULT ''"},
    }
    for table, cols in MIGRATIONS.items():
        have = {r["name"] for r in con.execute(f"PRAGMA table_info({table})")}
        for col, decl in cols.items():
            if col not in have:
                con.execute(f"ALTER TABLE {table} ADD COLUMN {col} {decl}")
    con.execute("UPDATE films SET status='erreur', error='Interrompu par un redémarrage' WHERE status IN ('en attente','en cours')")


def user_row(name: str):
    with db() as con:
        return con.execute("SELECT * FROM users WHERE username=?", (name,)).fetchone()


def users_exist() -> bool:
    with db() as con:
        return con.execute("SELECT 1 FROM users LIMIT 1").fetchone() is not None


def create_user(name: str, pwd: str, role: str = "user"):
    with db() as con:
        con.execute("INSERT INTO users (username, pw_hash, role, created) VALUES (?,?,?,?)",
                    (name, hash_password(pwd), role, dt.datetime.now(TZ).isoformat(timespec="seconds")))
    try:
        ensure_journal(name)
    except NameError:  # au tout premier démarrage, les fonctions du journal sont définies plus bas
        pass


# Premier démarrage : soit ADMIN_USER / ADMIN_PASSWORD, soit un code d'installation affiché dans les logs
SETUP_FILE = DATA / ".code-installation"
if not users_exist():
    if os.environ.get("ADMIN_USER") and os.environ.get("ADMIN_PASSWORD"):
        try:
            name = validate_username(os.environ["ADMIN_USER"])
            create_user(name, validate_password(os.environ["ADMIN_PASSWORD"], name), "admin")
            print(f"[installation] compte administrateur « {name} » créé", flush=True)
        except HTTPException as e:
            raise SystemExit(f"ADMIN_USER / ADMIN_PASSWORD invalides : {e.detail}")
    else:
        if not SETUP_FILE.exists():
            SETUP_FILE.write_text("-".join(secrets.token_hex(2).upper() for _ in range(3)))
            os.chmod(SETUP_FILE, 0o600)
        code = SETUP_FILE.read_text().strip()
        print("=" * 60 + f"\n  PREMIÈRE INSTALLATION\n  Ouvre l'appli et saisis ce code : {code}\n" + "=" * 60, flush=True)


def reminders_of(s: dict) -> list:
    try:
        times = json.loads(s.get("reminders") or "[]")
    except ValueError:
        times = []
    if not isinstance(times, list):
        times = []
    return sorted({t for t in times if isinstance(t, str) and len(t) == 5})


FILM_ASPECTS = ("16:9", "9:16", "1:1", "4:5")
FILM_FITS = ("flou", "recadrer", "bandes")
DEFAULT_FORMAT = {"from": "2000-01-01", "aspect": "16:9", "fit": "flou"}


def formats_of(s: dict) -> list:
    """Historique des formats du film : chacun s'applique à partir de sa date (« à partir du 1er janvier 2027… »)."""
    try:
        items = json.loads(s.get("film_formats") or "[]")
    except ValueError:
        items = []
    items = [i for i in items if isinstance(i, dict) and i.get("aspect") in FILM_ASPECTS and i.get("fit") in FILM_FITS]
    if not items:
        prefs = json.loads(s.get("export_prefs") or "{}") if s.get("export_prefs") else {}
        items = [{**DEFAULT_FORMAT, "aspect": prefs.get("aspect", "16:9") if prefs.get("aspect") in FILM_ASPECTS else "16:9",
                  "fit": prefs.get("fit", "flou") if prefs.get("fit") in FILM_FITS else "flou"}]
    return sorted(items, key=lambda i: i["from"])


def format_for(s: dict, day: str) -> dict:
    current = formats_of(s)[0]
    for f in formats_of(s):
        if f["from"] <= day:
            current = f
    return current


def settings_for(user: str) -> dict:
    with db() as con:
        con.execute("INSERT OR IGNORE INTO settings (user) VALUES (?)", (user,))
        return dict(con.execute("SELECT * FROM settings WHERE user=?", (user,)).fetchone())


# ---------------------------------------------------------------- journal au format ouvert
# Les fichiers JSON de chaque jour sont LA référence. La base « items/days » n'est qu'un index,
# reconstruit à partir des fichiers (ce qui permet de synchroniser le dossier depuis ailleurs).
_journal_locks: dict = defaultdict(threading.RLock)


def jroot(user: str) -> Path:
    return MEDIA / user / JOURNAL_NAME


def jpath(user: str, rel: str) -> Path:
    """Chemin absolu d'un fichier du journal, en refusant toute sortie du dossier."""
    root = jroot(user).resolve()
    p = (root / rel).resolve()
    if p != root and not str(p).startswith(str(root) + os.sep):
        raise HTTPException(400, "Chemin invalide")
    return p


def now_iso() -> str:
    return dt.datetime.now(TZ).isoformat(timespec="seconds")


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(1024 * 1024):
            h.update(chunk)
    return h.hexdigest()


def day_file(user: str, day: str) -> Path:
    return jroot(user) / day[:4] / f"{day}.json"


def ensure_journal(user: str):
    root = jroot(user)
    root.mkdir(parents=True, exist_ok=True)
    jf = root / "journal.json"
    if not jf.exists():
        write_json(jf, {"format": "une-seconde", "version": 1, "titre": "Mon année", "cree": now_iso(),
                        "reglages": {"duree_par_defaut": settings_for(user)["clip_duration"]}})


def write_json(path: Path, data: dict):
    path.parent.mkdir(parents=True, exist_ok=True)
    part = path.with_name(path.name + ".partiel")
    part.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    part.replace(path)


def load_day(user: str, day: str) -> dict:
    f = day_file(user, day)
    if f.exists():
        try:
            data = json.loads(f.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                data.setdefault("reserve", [])
                return data
        except ValueError:
            print(f"[journal] fichier illisible : {f}", flush=True)
    return {"jour": day, "choisi": None, "legende": "", "reserve": []}


def all_items(data: dict) -> list:
    return ([data["choisi"]] if data.get("choisi") else []) + list(data.get("reserve", []))


def next_number(data: dict) -> int:
    nums = [int(i.get("numero", 1)) for i in all_items(data)]
    return max(nums, default=0) + 1


def item_rel(day: str, n: int, ext: str, chosen: bool) -> str:
    return f"{day[:4]}/{day}{ext}" if chosen else f"{day[:4]}/reserve/{day}_{n}{ext}"


def save_day(user: str, day: str, data: dict):
    """Écrit le fichier du jour (ou l'envoie à la corbeille s'il est vide), puis met l'index à jour."""
    data["jour"] = day
    data["modifie"] = now_iso()
    data["appareil"] = "serveur"
    f = day_file(user, day)
    if not data.get("choisi") and not data.get("reserve"):
        if f.exists():
            to_trash(user, f)
        with db() as con:
            con.execute("INSERT OR REPLACE INTO deleted_clips VALUES (?,?,?)", (user, day, now_iso()))
    else:
        write_json(f, data)
        with db() as con:
            con.execute("DELETE FROM deleted_clips WHERE user=? AND day=?", (user, day))
    index_day(user, day, data if f.exists() else None)


def clean_crop(c) -> dict | None:
    """Cadrage choisi à la main : position (0 = bord gauche/haut, 1 = bord droit/bas) et zoom (1 à 4).
    Absent = cadrage automatique selon le réglage « Mon film »."""
    if not isinstance(c, dict):
        return None
    try:
        x, y, z = float(c.get("x", .5)), float(c.get("y", .5)), float(c.get("zoom", 1))
    except (TypeError, ValueError):
        return None
    if not all(math.isfinite(v) for v in (x, y, z)):
        return None
    return {"x": round(min(1, max(0, x)), 4), "y": round(min(1, max(0, y)), 4), "zoom": round(min(4, max(1, z)), 3)}


def index_day(user: str, day: str, data: dict | None):
    with db() as con:
        con.execute("DELETE FROM items WHERE user=? AND day=?", (user, day))
        con.execute("DELETE FROM days WHERE user=? AND day=?", (user, day))
        if not data:
            return
        con.execute("INSERT INTO days (user, day, caption, modified, device) VALUES (?,?,?,?,?)",
                    (user, day, str(data.get("legende") or "")[:200], data.get("modifie", ""), data.get("appareil", "")))
        for it in all_items(data):
            n = int(it.get("numero", 1))
            con.execute("INSERT OR REPLACE INTO items (user, id, day, n, file, kind, chosen, duration, sound, forward, "
                        "sha256, size, created, shot_at, original, start, rotation, client_id, crop, fit) "
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", (
                user, f"{day}_{n}", day, n, it.get("fichier", ""), it.get("type", "video"),
                1 if it is data.get("choisi") else 0, float(it.get("duree", 1) or 1), 1 if it.get("son", True) else 0,
                1 if it.get("son_en_avant") else 0, it.get("sha256", ""), int(it.get("taille", 0) or 0),
                it.get("ajoute", ""), it.get("date_tournage") or "", it.get("original") or "",
                float(it.get("debut", 0) or 0), int(it.get("rotation", 0) or 0), it.get("client_id", ""),
                json.dumps(clean_crop(it.get("cadrage"))) if clean_crop(it.get("cadrage")) else "",
                it.get("adaptation") if it.get("adaptation") in FILM_FITS else ""))


def reindex_user(user: str):
    """Reconstruit l'index d'un utilisateur à partir de ses fichiers."""
    root = jroot(user)
    with db() as con:
        con.execute("DELETE FROM items WHERE user=?", (user,))
        con.execute("DELETE FROM days WHERE user=?", (user,))
    if not root.exists():
        return 0
    count = 0
    for f in sorted(root.glob("[0-9][0-9][0-9][0-9]/[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9].json")):
        day = f.stem
        try:
            dt.date.fromisoformat(day)
            data = json.loads(f.read_text(encoding="utf-8"))
        except ValueError:
            print(f"[journal] ignoré (illisible) : {f}", flush=True)
            continue
        # on ne garde que les éléments dont le fichier existe vraiment, DANS le journal
        def ok(it):
            try:
                return isinstance(it, dict) and jpath(user, str(it.get("fichier", "-"))).is_file()
            except HTTPException:
                print(f"[journal] chemin refusé dans {f.name}", flush=True)
                return False
        if data.get("choisi") and not ok(data["choisi"]):
            data["choisi"] = None
        data["reserve"] = [i for i in data.get("reserve", []) if ok(i)]
        if data.get("choisi") or data["reserve"]:
            index_day(user, day, data)
            count += 1
    return count


def to_trash(user: str, path: Path):
    """Envoie un fichier dans la corbeille du journal (gardé 30 jours)."""
    root = jroot(user)
    if not path.exists():
        return
    rel = path.relative_to(root)
    target = root / "corbeille" / dt.datetime.now(TZ).strftime("%Y%m%d-%H%M%S") / rel
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.move(str(path), str(target))


def purge_trash():
    limit = time.time() - 30 * 86400
    for user_dir in MEDIA.iterdir() if MEDIA.exists() else []:
        trash = user_dir / JOURNAL_NAME / "corbeille"
        for d in trash.iterdir() if trash.exists() else []:
            if d.is_dir() and d.stat().st_mtime < limit:
                shutil.rmtree(d, ignore_errors=True)


def thumb_for(user: str, it: dict) -> Path:
    key = (it.get("sha256") or hashlib.sha1(it.get("fichier", "").encode()).hexdigest())[:24]
    t = jroot(user) / ".cache" / "miniatures" / f"{key}.jpg"
    if not t.exists():
        src = jpath(user, it["fichier"])
        if src.exists():
            try:
                make_thumb(src, t, it.get("type", "video"), float(it.get("duree", 1) or 1))
            except Exception as e:  # noqa: BLE001
                print(f"[miniature] {e}", flush=True)
    return t


def swap_in(user: str, data: dict, item: dict):
    """Fait d'un élément de la réserve la seconde choisie du jour (l'ancienne passe en réserve)."""
    day = data["jour"]
    old = data.get("choisi")
    data["reserve"] = [i for i in data["reserve"] if i is not item]
    if old:
        ext = Path(old["fichier"]).suffix
        rel = item_rel(day, int(old.get("numero", 1)), ext, False)
        jpath(user, rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(jpath(user, old["fichier"])), str(jpath(user, rel)))
        old["fichier"] = rel
        data["reserve"].append(old)
    ext = Path(item["fichier"]).suffix
    rel = item_rel(day, int(item.get("numero", 1)), ext, True)
    shutil.move(str(jpath(user, item["fichier"])), str(jpath(user, rel)))
    item["fichier"] = rel
    data["choisi"] = item


def find_item(data: dict, n: int) -> dict | None:
    return next((i for i in all_items(data) if int(i.get("numero", 1)) == n), None)


def parse_item_id(item_id: str) -> tuple:
    try:
        day, n = item_id.rsplit("_", 1)
        dt.date.fromisoformat(day)
        return day, int(n)
    except ValueError:
        raise HTTPException(400, "Identifiant d'élément invalide")


def migrate_legacy():
    """Convertit l'ancienne organisation (clips/, originaux/, music/, films/) vers le format ouvert."""
    flag = DATA / "format-ouvert.ok"
    if flag.exists():
        return
    moved = 0
    with db() as con:
        rows = [dict(r) for r in con.execute("SELECT * FROM clips")]
        music = [dict(r) for r in con.execute("SELECT * FROM music")]
        films = [dict(r) for r in con.execute("SELECT id, user FROM films")]
    for r in rows:
        user, day = r["user"], r["day"]
        src = LEGACY["clips"] / user / f"{day}.mp4"
        if not src.exists():
            continue
        ensure_journal(user)
        data = load_day(user, day)
        if data.get("choisi"):
            continue
        rel = item_rel(day, 1, ".mp4", True)
        jpath(user, rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(src), str(jpath(user, rel)))
        (LEGACY["clips"] / user / f"{day}.jpg").unlink(missing_ok=True)  # ancienne miniature
        orig_rel = None
        if r.get("original") and (LEGACY["originaux"] / user / r["original"]).exists():
            orig_rel = f"originaux/{day[:4]}/{day}_1{Path(r['original']).suffix}"
            jpath(user, orig_rel).parent.mkdir(parents=True, exist_ok=True)
            shutil.move(str(LEGACY["originaux"] / user / r["original"]), str(jpath(user, orig_rel)))
        data["choisi"] = {"numero": 1, "fichier": rel, "type": "video", "duree": r.get("duration") or 1,
                          "son": True, "son_en_avant": False, "sha256": r.get("sha256") or sha256_file(jpath(user, rel)),
                          "taille": jpath(user, rel).stat().st_size, "ajoute": r.get("created") or now_iso(),
                          "original": orig_rel, "client_id": r.get("client_id") or ""}
        save_day(user, day, data)
        moved += 1
    for m in music:
        src = LEGACY["music"] / m["user"] / m["file"]
        if src.exists():
            (jroot(m["user"]) / "musiques").mkdir(parents=True, exist_ok=True)
            shutil.move(str(src), str(jroot(m["user"]) / "musiques" / m["file"]))
    for f in films:
        src = LEGACY["films"] / f"{f['id']}.mp4"
        if src.exists():
            (jroot(f["user"]) / "exports").mkdir(parents=True, exist_ok=True)
            shutil.move(str(src), str(jroot(f["user"]) / "exports" / f"{f['id']}.mp4"))
    with db() as con:
        con.execute("DELETE FROM clips")
    for f in LEGACY["clips"].rglob("*.jpg") if LEGACY["clips"].exists() else []:
        if not f.with_suffix(".mp4").exists():  # miniature orpheline
            f.unlink(missing_ok=True)
    for d in LEGACY.values():
        for sub in sorted(d.rglob("*"), reverse=True) if d.exists() else []:
            if sub.is_dir():
                try:
                    sub.rmdir()
                except OSError:
                    pass
        try:
            d.rmdir()
        except OSError:
            pass
    flag.write_text(now_iso())
    if moved:
        print(f"[migration] {moved} seconde(s) converties au format ouvert", flush=True)


def music_path(user: str, file: str) -> Path:
    return jroot(user) / "musiques" / file


def film_path(user: str, fid: str) -> Path:
    return jroot(user) / "exports" / f"{fid}.mp4"


# ---------------------------------------------------------------- session
COOKIE, SESSION_DAYS = "unesec_session", 180


def _session_key(row) -> bytes:
    # le hash du mot de passe entre dans la clé : changer le mot de passe déconnecte les autres appareils
    return SECRET + hashlib.sha256(row["pw_hash"].encode()).digest()


def sign(user: str) -> str:
    row = user_row(user)
    payload = f"{user}|{row['session_gen']}|{int(time.time()) + SESSION_DAYS * 86400}"
    return f"{payload}|{hmac.new(_session_key(row), payload.encode(), hashlib.sha256).hexdigest()}"


PUBLIC_PATHS = {"/api/login", "/api/logout", "/api/setup", "/api/register", "/api/token", "/api/reset",
                "/api/ping", "/api/devices/claim", "/healthz"}


def user_from_cookie(raw: str):
    """Renvoie la ligne utilisateur si le cookie est valide, sinon None."""
    try:
        user, gen, exp, sig = raw.split("|")
    except ValueError:
        return None
    row = user_row(user)
    if not row or row["disabled"]:
        return None
    try:
        good = hmac.new(_session_key(row), f"{user}|{gen}|{exp}".encode(), hashlib.sha256).hexdigest()
        if hmac.compare_digest(sig, good) and int(exp) > time.time() and int(gen) == row["session_gen"]:
            return row
    except ValueError:
        pass
    return None


def user_from_device(auth_header: str):
    """Appli mobile : en-tête « Authorization: Bearer <jeton d'appareil> »."""
    if not auth_header.lower().startswith("bearer "):
        return None
    th = hashlib.sha256(auth_header[7:].strip().encode()).hexdigest()
    with db() as con:
        dev = con.execute("SELECT * FROM devices WHERE token_hash=?", (th,)).fetchone()
        if not dev:
            return None
        row = con.execute("SELECT * FROM users WHERE username=?", (dev["user"],)).fetchone()
        if not row or row["disabled"]:
            return None
        if not dev["last_seen"] or dev["last_seen"][:16] != dt.datetime.now(TZ).isoformat()[:16]:
            con.execute("UPDATE devices SET last_seen=? WHERE id=?", (dt.datetime.now(TZ).isoformat(timespec="seconds"), dev["id"]))
    return row


def current_user(request: Request) -> str:
    row = user_from_cookie(request.cookies.get(COOKIE, "")) or user_from_device(request.headers.get("authorization", ""))
    if not row:
        raise HTTPException(401, "Non connecté")
    return row["username"]


def require_admin(request: Request) -> str:
    # l'administration n'est jamais accessible avec un jeton de téléphone : session web uniquement
    row = user_from_cookie(request.cookies.get(COOKIE, ""))
    if not row:
        raise HTTPException(401, "Non connecté")
    if row["role"] != "admin":
        raise HTTPException(403, "Réservé aux administrateurs")
    return row["username"]


def session_response(user: str, request: Request, body: dict) -> JSONResponse:
    with db() as con:
        con.execute("UPDATE users SET last_login=? WHERE username=?", (dt.datetime.now(TZ).isoformat(timespec="seconds"), user))
    resp = JSONResponse(body)
    https = request.url.scheme == "https" or request.headers.get("x-forwarded-proto") == "https"
    resp.set_cookie(COOKIE, sign(user), max_age=SESSION_DAYS * 86400, httponly=True, samesite="lax", secure=https)
    return resp


# --- anti force brute : par adresse IP et par compte
_fails_ip: dict = defaultdict(deque)
_fails_user: dict = defaultdict(deque)
_fail_lock = threading.Lock()
WINDOW = 15 * 60


def _recent(q: deque, now: float) -> int:
    while q and q[0] < now - WINDOW:
        q.popleft()
    return len(q)


def login_blocked(ip: str, user: str) -> bool:
    now = time.time()
    with _fail_lock:
        return _recent(_fails_ip[ip], now) >= 5 or _recent(_fails_user[user], now) >= 20


def login_failed(ip: str, user: str):
    now = time.time()
    with _fail_lock:
        _fails_ip[ip].append(now)
        _fails_user[user].append(now)


def login_ok(ip: str):
    with _fail_lock:
        _fails_ip.pop(ip, None)


# ---------------------------------------------------------------- dates en français
JOURS_C = ["lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim."]
JOURS_L = ["lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"]
MOIS_C = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."]
MOIS_L = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre"]


def date_text(d: dt.date, fmt: str) -> str:
    if fmt == "numerique":
        return d.strftime("%d/%m/%Y")
    if fmt == "long":
        return f"{JOURS_L[d.weekday()]} {d.day} {MOIS_L[d.month - 1]} {d.year}"
    if fmt == "jour-mois":
        return f"{d.day} {MOIS_L[d.month - 1]}"
    return f"{JOURS_C[d.weekday()]} {d.day} {MOIS_C[d.month - 1]} {d.year}"  # abrégé


def today() -> dt.date:
    return dt.datetime.now(TZ).date()


def parse_day(s: str) -> dt.date:
    try:
        return dt.date.fromisoformat(str(s))
    except ValueError:
        raise HTTPException(400, "Date invalide")


def streaks(user: str) -> dict:
    with db() as con:
        days = sorted(r["day"] for r in con.execute("SELECT day FROM items WHERE user=? AND chosen=1", (user,)))
    have = set(days)
    t = today()
    d = t if t.isoformat() in have else t - dt.timedelta(days=1)
    cur = 0
    while d.isoformat() in have:
        cur += 1
        d -= dt.timedelta(days=1)
    best, run_len, prev = 0, 0, None
    for s_ in days:
        day = dt.date.fromisoformat(s_)
        run_len = run_len + 1 if prev and (day - prev).days == 1 else 1
        best, prev = max(best, run_len), day
    return {"streak": cur, "best_streak": best, "today_done": t.isoformat() in have, "total": len(days),
            "first_day": days[0] if days else None}


MILESTONES = [3, 7, 14, 30, 50, 100, 150, 200, 250, 300, 365, 500, 730, 1000]


# ---------------------------------------------------------------- polices
def list_fonts() -> list:
    fonts = []
    for base in FONT_DIRS:
        if base.exists():
            for f in sorted(base.rglob("*")):
                if f.suffix.lower() in (".ttf", ".otf") and f.is_file() and font_ok(str(f)):
                    fonts.append({"id": str(f), "name": f.stem.replace("-", " ").replace("_", " "),
                                  "custom": base == USER_FONTS})
    fonts.sort(key=lambda x: (not x["custom"], x["name"].lower()))
    return fonts


UNSAFE_CHARS = set("'\\;[],=\n\r%")


def font_ok(path: str) -> bool:
    if not path or any(c in UNSAFE_CHARS for c in path):
        return False
    p = Path(path).resolve()
    return p.suffix.lower() in (".ttf", ".otf") and p.is_file() and any(
        str(p).startswith(str(b.resolve()) + os.sep) for b in FONT_DIRS)


DEFAULT_FONT = next((f["id"] for f in list_fonts() if f["name"] in ("DejaVuSans Bold", "arialbd")),
                    (list_fonts() or [{"id": ""}])[0]["id"])

# ---------------------------------------------------------------- ffmpeg
def ff_path(path) -> str:
    """Chemin utilisable dans un filtre ffmpeg, y compris sous Windows (C\\:/...)."""
    return Path(path).as_posix().replace(":", "\\:")


def run(cmd: list):
    p = subprocess.run(cmd, capture_output=True, text=True)
    if p.returncode != 0:
        raise RuntimeError(p.stderr.strip()[-1500:] or "erreur inconnue")
    return p


class BadMedia(Exception):
    pass


VIDEO_FORMATS = {"mov": ".mp4", "matroska": ".mkv", "avi": ".avi", "mpegts": ".ts"}
PHOTO_FORMATS = {"jpeg": ".jpg", "png": ".png", "webp": ".webp"}
AUDIO_FORMATS = {"mp3": ".mp3", "wav": ".wav", "flac": ".flac", "ogg": ".ogg", "mov": ".m4a", "aac": ".aac",
                 "matroska": ".mka"}


def sniff(path: Path, kind: str) -> str:
    """Identifie le conteneur d'après les octets du fichier (jamais d'après son nom)."""
    with path.open("rb") as f:
        h = f.read(4096)
    fmt = None
    if len(h) >= 12 and h[4:8] in (b"ftyp", b"moov", b"mdat", b"wide", b"free", b"skip"):
        fmt = "mov"
    elif h[:4] == b"\x1a\x45\xdf\xa3":
        fmt = "matroska"
    elif h[:4] == b"RIFF" and h[8:12] == b"AVI ":
        fmt = "avi"
    elif h[:4] == b"RIFF" and h[8:12] == b"WAVE":
        fmt = "wav"
    elif len(h) >= 377 and h[0] == 0x47 and h[188] == 0x47 and h[376] == 0x47:
        fmt = "mpegts"
    elif h[:3] == b"ID3" or (len(h) > 1 and h[0] == 0xFF and (h[1] & 0xE6) == 0xE2):
        fmt = "mp3"
    elif len(h) > 1 and h[0] == 0xFF and (h[1] & 0xF6) == 0xF0:
        fmt = "aac"
    elif h[:4] == b"fLaC":
        fmt = "flac"
    elif h[:4] == b"OggS":
        fmt = "ogg"
    if kind == "media":  # vidéo OU photo
        if h[:3] == b"\xff\xd8\xff":
            return "jpeg"
        if h[:8] == b"\x89PNG\r\n\x1a\n":
            return "png"
        if h[:4] == b"RIFF" and h[8:12] == b"WEBP":
            return "webp"
        kind = "video"
    allowed = VIDEO_FORMATS if kind == "video" else AUDIO_FORMATS
    if fmt not in allowed:
        raise BadMedia("format non pris en charge")
    return fmt


FF_SAFE = ["-protocol_whitelist", "file"]


def probe(path: Path, fmt: str | None = None) -> dict:
    cmd = ["ffprobe", "-v", "error", *FF_SAFE]
    if fmt:
        cmd += ["-f", fmt]
    return json.loads(run(cmd + ["-print_format", "json", "-show_streams", "-show_format", str(path)]).stdout)


def media_duration(path: Path) -> float:
    return float(probe(path).get("format", {}).get("duration") or 0)


ROTATIONS = {0: "", 90: "transpose=1,", 180: "hflip,vflip,", 270: "transpose=2,"}


def make_master(src: Path, dst: Path, start: float, duration: float, rotation: int, keep_audio: bool,
                fmt: str):
    """Découpe la seconde choisie, applique la rotation, garde l'orientation d'origine."""
    info = probe(src, fmt)
    if not any(s.get("codec_type") == "video" for s in info.get("streams", [])):
        raise RuntimeError("Ce fichier ne contient pas de vidéo")
    has_audio = any(s.get("codec_type") == "audio" for s in info.get("streams", []))
    total = float(info.get("format", {}).get("duration") or 0)
    if total and start + 0.1 > total:
        start = max(0.0, total - duration)
    vf = (f"[0:v]{ROTATIONS[rotation]}scale='min({MASTER_MAX},iw)':'min({MASTER_MAX},ih)':"
          f"force_original_aspect_ratio=decrease,scale=trunc(iw/2)*2:trunc(ih/2)*2,"
          f"fps=30,setsar=1,format=yuv420p,tpad=stop_mode=clone:stop_duration={duration}[v]")
    af = ("[0:a:0]aresample=48000,aformat=channel_layouts=stereo,apad[a]" if keep_audio and has_audio
          else "[1:a]anull[a]")
    run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", *FF_SAFE, "-f", fmt,
         "-ss", f"{start:.3f}", "-i", str(src), "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
         "-filter_complex", f"{vf};{af}", "-map", "[v]", "-map", "[a]", "-t", f"{duration}",
         "-map_metadata", "-1", "-map_chapters", "-1",  # retire la localisation GPS et les autres métadonnées
         "-c:v", "libx264", "-preset", "veryfast", "-crf", "18",
         "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", str(dst)])


def shot_date_video(info: dict) -> str | None:
    tags = info.get("format", {}).get("tags", {}) or {}
    raw = tags.get("creation_time") or tags.get("com.apple.quicktime.creationdate")
    if not raw:
        return None
    try:
        return dt.datetime.fromisoformat(raw.replace("Z", "+00:00")).astimezone(TZ).isoformat(timespec="seconds")
    except ValueError:
        return None


PHOTO_MAX = 2560


def make_photo(src: Path, dst: Path, rotation: int) -> str | None:
    """Photo : orientation appliquée, redimensionnée, sans aucune métadonnée (donc sans GPS)."""
    import warnings
    from PIL import Image, ImageOps
    Image.MAX_IMAGE_PIXELS = 250_000_000  # jusqu'aux photos 200 Mpx des téléphones récents ; au-delà : refusé
    warnings.simplefilter("error", Image.DecompressionBombWarning)
    with Image.open(src) as im:
        if im.format == "JPEG":
            im.draft("RGB", (PHOTO_MAX * 2, PHOTO_MAX * 2))  # décodage réduit : beaucoup moins de mémoire
        shot = None
        try:
            exif = im.getexif()
            raw = exif.get_ifd(0x8769).get(0x9003) or exif.get(0x0132)
            if raw:
                shot = dt.datetime.strptime(str(raw).strip()[:19], "%Y:%m:%d %H:%M:%S").replace(tzinfo=TZ).isoformat()
        except (ValueError, KeyError, AttributeError, TypeError):
            pass
        im = ImageOps.exif_transpose(im).convert("RGB")
        if rotation:
            im = im.rotate(-rotation, expand=True)
        im.thumbnail((PHOTO_MAX, PHOTO_MAX))
        im.save(dst, "JPEG", quality=90, optimize=True)
    return shot


def make_thumb(src: Path, dst: Path, kind: str, duration: float = 1.0):
    dst.parent.mkdir(parents=True, exist_ok=True)
    if kind == "photo":
        from PIL import Image
        with Image.open(src) as im:
            im = im.convert("RGB")
            im.thumbnail((480, 480))
            im.save(dst, "JPEG", quality=80)
    else:
        run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-ss", f"{min(0.4, duration / 2):.2f}",
             "-i", str(src), "-frames:v", "1", "-vf", "scale=480:-2", "-q:v", "4", str(dst)])


# ---------------------------------------------------------------- export
ASPECTS = {"16:9": (16, 9), "9:16": (9, 16), "1:1": (1, 1), "4:5": (4, 5)}
RESOLUTIONS = {"720": 720, "1080": 1080, "2160": 2160}
POSITIONS = {
    "haut-gauche": ("{m}", "{m}"), "haut-centre": ("(w-tw)/2", "{m}"), "haut-droite": ("w-tw-{m}", "{m}"),
    "bas-gauche": ("{m}", "h-th-{m}"), "bas-centre": ("(w-tw)/2", "h-th-{m}"), "bas-droite": ("w-tw-{m}", "h-th-{m}"),
}
SIZES = {"petite": 0.04, "moyenne": 0.06, "grande": 0.085}
DEFAULT_EXPORT = {
    "aspect": "16:9", "resolution": "1080", "codec": "h264", "quality": "haute", "fit": "flou",
    "dates": True, "date_position": "bas-gauche", "date_font": "", "date_size": "moyenne",
    "date_color": "blanc", "date_format": "abrege",
    "music_id": "", "music_mode": "mixer", "music_volume": 80, "clip_volume": 100,
    "clip_length": "origine", "text_mode": "date", "fade_in": 1.0, "fade_out": 3.0, "duck_level": 25,
    "photo_zoom": True,
}


def target_size(aspect: str, res: str) -> tuple:
    a, b = ASPECTS[aspect]
    short = RESOLUTIONS[res]
    if a >= b:
        w, h = short * a / b, short
    else:
        w, h = short, short * b / a
    return int(w) // 2 * 2, int(h) // 2 * 2


def clean_export(p: dict) -> dict:
    out = dict(DEFAULT_EXPORT)
    if "dates" in p and "text_mode" not in p:  # anciens réglages enregistrés
        p = {**p, "text_mode": "date" if p["dates"] else "aucun"}
    out.update({k: v for k, v in p.items() if k in DEFAULT_EXPORT})
    checks = {"aspect": ASPECTS, "resolution": RESOLUTIONS, "codec": ("h264", "h265"),
              "quality": ("standard", "haute"), "fit": ("flou", "recadrer", "bandes"),
              "date_position": POSITIONS, "date_size": SIZES, "date_color": ("blanc", "noir"),
              "date_format": ("abrege", "long", "numerique", "jour-mois"), "music_mode": ("mixer", "remplacer"),
              "clip_length": ("origine", "1", "1.5", "2", "3"),
              "text_mode": ("date", "legende", "les-deux", "aucun")}
    for k, allowed in checks.items():
        if out[k] not in allowed:
            raise HTTPException(400, f"Valeur invalide pour {k}")
    out["dates"] = out["text_mode"] != "aucun"
    out["photo_zoom"] = bool(out["photo_zoom"])
    for k in ("fade_in", "fade_out"):
        try:
            out[k] = max(0.0, min(10.0, float(out[k])))
        except (TypeError, ValueError):
            raise HTTPException(400, f"Valeur invalide pour {k}")
    out["duck_level"] = max(0, min(100, int(out["duck_level"])))
    if out["date_font"] and not font_ok(out["date_font"]):
        raise HTTPException(400, "Police introuvable")
    for k in ("music_volume", "clip_volume"):
        out[k] = max(0, min(200, int(out[k])))
    return out


def segment_cmd(src: Path, dst: Path, wav: Path, dur: float, p: dict, W: int, H: int,
                text: str | None, txt_file: Path, kind: str = "video", forward: bool = False,
                sound: bool = True, crop: dict | None = None, item_fit: str = "") -> list:
    fit = item_fit if item_fit in FILM_FITS else p["fit"]  # une seconde peut avoir sa propre adaptation
    if crop:  # cadrage choisi à la main : on remplit le cadre, zoom et position libres
        z = crop["zoom"]
        vf = (f"[0:v]scale=w='trunc(iw*max({W}/iw,{H}/ih)*{z}/2)*2+2':h='trunc(ih*max({W}/iw,{H}/ih)*{z}/2)*2+2',"
              f"crop={W}:{H}:'(iw-{W})*{crop['x']}':'(ih-{H})*{crop['y']}'")
    elif fit == "recadrer":
        vf = f"[0:v]scale={W}:{H}:force_original_aspect_ratio=increase,crop={W}:{H}"
    elif fit == "bandes":
        vf = f"[0:v]scale={W}:{H}:force_original_aspect_ratio=decrease,pad={W}:{H}:(ow-iw)/2:(oh-ih)/2:black"
    else:
        sw, sh = W // 8 // 2 * 2, H // 8 // 2 * 2
        vf = (f"[0:v]split[a][b];[a]scale={sw}:{sh}:force_original_aspect_ratio=increase,crop={sw}:{sh},"
              f"boxblur=8:2,scale={W}:{H}[bg];[b]scale={W}:{H}:force_original_aspect_ratio=decrease[fg];"
              f"[bg][fg]overlay=(W-w)/2:(H-h)/2")
    vf += ",setsar=1"
    if kind == "photo" and p.get("photo_zoom", True):
        frames = max(1, round(dur * 30))
        up = 2 if max(W, H) <= 1920 else 1  # image agrandie pour un zoom fluide
        vf += (f",scale={W * up}:{H * up},zoompan=z='1+0.08*on/{frames}':x='iw/2-(iw/zoom/2)':"
               f"y='ih/2-(ih/zoom/2)':d=1:s={W}x{H}:fps=30")
    vf += f",fps=30,format=yuv420p,tpad=stop_mode=clone:stop_duration={dur}"
    if text:
        txt_file.write_text(text, encoding="utf-8")
        short = min(W, H)
        size = max(12, round(short * SIZES[p["date_size"]]))
        m = round(short * 0.05)
        x, y = (s.format(m=m) for s in POSITIONS[p["date_position"]])
        txt = ff_path(txt_file)
        color, border = ("white", "black@0.55") if p["date_color"] == "blanc" else ("black", "white@0.55")
        font = ff_path(p["date_font"] or DEFAULT_FONT)
        vf += (f",drawtext=fontfile='{font}':textfile='{txt}':fontsize={size}:fontcolor={color}"
               f":borderw={max(1, size // 14)}:bordercolor={border}:x={x}:y={y}")
    vf += "[v]"
    music_only = bool(p["music_id"]) and p["music_mode"] == "remplacer"
    # « musique seule » : on coupe le son des vidéos, SAUF sur les séquences où il est mis en avant
    vol = 0 if (not sound or (music_only and not forward)) else p["clip_volume"] / 100
    # audio en WAV, coupé à l'échantillon près : aucun décalage même sur 365 clips
    a_in = "[1:a]" if kind == "photo" else "[0:a]"
    af = f"{a_in}aresample=48000,aformat=channel_layouts=stereo,volume={vol:.2f},apad,atrim=0:{dur}[a]"
    crf = {"h264": {"haute": 18, "standard": 23}, "h265": {"haute": 22, "standard": 27}}[p["codec"]][p["quality"]]
    vcodec = ["-c:v", "libx264", "-profile:v", "high"] if p["codec"] == "h264" else ["-c:v", "libx265", "-tag:v", "hvc1",
                                                                                     "-x265-params", "log-level=error"]
    inputs = (["-loop", "1", "-framerate", "30", "-t", f"{dur}", "-i", str(src),
               "-f", "lavfi", "-t", f"{dur}", "-i", "anullsrc=r=48000:cl=stereo"] if kind == "photo" else ["-i", str(src)])
    return ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", *inputs,
            "-filter_complex", f"{vf};{af}",
            "-map", "[v]", "-t", f"{dur}", "-an", *vcodec, "-preset", "veryfast", "-crf", str(crf), str(dst),
            "-map", "[a]", "-c:a", "pcm_s16le", str(wav)]


def build_export(film_id: str):
    with db() as con:
        row = dict(con.execute("SELECT * FROM films WHERE id=?", (film_id,)).fetchone())
    params = json.loads(row["params"])
    user, p = row["user"], params["render"]
    work = TMP / f"export-{film_id}"
    work.mkdir(exist_ok=True)
    try:
        with db() as con:
            con.execute("UPDATE films SET status='en cours' WHERE id=?", (film_id,))
            rows = con.execute(
                "SELECT i.*, d.caption FROM items i LEFT JOIN days d ON d.user = i.user AND d.day = i.day "
                "WHERE i.user=? AND i.chosen=1 AND i.day BETWEEN ? AND ? ORDER BY i.day",
                (user, params["start"], params["end"])).fetchall()
        cap = None if p["clip_length"] == "origine" else float(p["clip_length"])
        files = [(r["day"], min(r["duration"] or 1, cap) if cap else (r["duration"] or 1), jpath(user, r["file"]),
                  dict(r)) for r in rows]
        files = [f for f in files if f[2].exists()]
        if not files:
            raise RuntimeError("Aucun clip sur cette période")
        with db() as con:
            con.execute("UPDATE films SET total=? WHERE id=?", (len(files), film_id))
        W, H = target_size(p["aspect"], p["resolution"])
        vids, wavs, forward_windows, t0 = [], [], [], 0.0
        for i, (day, dur, src, it) in enumerate(files):
            seg, wav = work / f"{i:05d}.mp4", work / f"{i:05d}.wav"
            date_s = date_text(dt.date.fromisoformat(day), p["date_format"])
            caption = (it.get("caption") or "").strip()
            text = {"date": date_s, "legende": caption or None, "aucun": None,
                    "les-deux": f"{caption}\n{date_s}" if caption else date_s}[p["text_mode"]]
            forward = bool(it.get("forward"))
            if forward:
                forward_windows.append((t0, t0 + dur))
            run(segment_cmd(src, seg, wav, dur, p, W, H, text, work / "date.txt", kind=it.get("kind", "video"),
                            forward=forward, sound=bool(it.get("sound", 1)),
                            crop=clean_crop(json.loads(it["crop"])) if it.get("crop") else None,
                            item_fit=it.get("fit") or ""))
            t0 += dur
            vids.append(seg)
            wavs.append(wav)
            with db() as con:
                con.execute("UPDATE films SET progress=? WHERE id=?", (i + 1, film_id))
        for name, items in (("video", vids), ("audio", wavs)):
            (work / f"{name}.txt").write_text("".join(f"file '{Path(s).as_posix()}'\n" for s in items))
        jv, ja = work / "video.mp4", work / "audio.wav"
        run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-f", "concat", "-safe", "0",
             "-i", str(work / "video.txt"), "-c", "copy", str(jv)])
        run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-f", "concat", "-safe", "0",
             "-i", str(work / "audio.txt"), "-c", "copy", str(ja)])
        total = round(sum(f[1] for f in files), 3)
        music = None
        if p["music_id"]:
            with db() as con:
                m = con.execute("SELECT file FROM music WHERE id=? AND user=?", (p["music_id"], user)).fetchone()
            if m and music_path(user, m["file"]).exists():
                music = music_path(user, m["file"])
                music_fmt = sniff(music, "audio")
        cmd = ["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", str(jv), "-i", str(ja)]
        if music:
            mv = p["music_volume"] / 100
            cmd += ["-stream_loop", "-1", "-f", music_fmt, "-i", str(music)]
            mus = f"[2:a]aresample=48000,aformat=channel_layouts=stereo,atrim=0:{total},asetpts=N/SR/TB"
            # la musique baisse doucement (0,3 s) autour des séquences dont le son est mis en avant
            if forward_windows:
                ramp, low = 0.3, p["duck_level"] / 100
                terms = "+".join(f"clip(min((t-{a - ramp:.3f})/{ramp},({b + ramp:.3f}-t)/{ramp}),0,1)"
                                 for a, b in forward_windows)
                mus += f",volume=eval=frame:volume='{mv:.3f}*(1-{1 - low:.3f}*clip({terms},0,1))'"
            else:
                mus += f",volume={mv:.3f}"
            fi, fo = min(p["fade_in"], total / 2), min(p["fade_out"], total / 2)
            if fi > 0:
                mus += f",afade=t=in:st=0:d={fi:.2f}"
            if fo > 0:
                mus += f",afade=t=out:st={total - fo:.3f}:d={fo:.2f}"
            if p["music_mode"] == "mixer" or forward_windows:
                fc = f"{mus}[m];[1:a][m]amix=inputs=2:duration=first:normalize=0[a]"
            else:
                fc = f"{mus}[a]"
            cmd += ["-filter_complex", fc, "-map", "0:v", "-map", "[a]"]
        else:
            cmd += ["-map", "0:v", "-map", "1:a"]
        out = film_path(user, film_id)
        out.parent.mkdir(parents=True, exist_ok=True)
        run(cmd + ["-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-t", f"{total}", "-map_metadata", "-1",
                   "-movflags", "+faststart", str(out)])
        with db() as con:
            con.execute("UPDATE films SET status='prêt', seconds=? WHERE id=?", (round(total, 1), film_id))
    except Exception as e:  # noqa: BLE001
        print(f"[export {film_id}] {e}", flush=True)
        msg = str(e) if str(e) == "Aucun clip sur cette période" else "Le montage a échoué (détails dans les logs du conteneur)"
        with db() as con:
            con.execute("UPDATE films SET status='erreur', error=? WHERE id=?", (msg, film_id))
    finally:
        shutil.rmtree(work, ignore_errors=True)


export_queue: "queue.Queue[str]" = queue.Queue()


def export_worker():
    while True:
        film_id = export_queue.get()
        build_export(film_id)


threading.Thread(target=export_worker, daemon=True).start()

# ---------------------------------------------------------------- sauvegardes
BACKUP_TIME = os.environ.get("BACKUP_TIME", "03:30")
BACKUP_KEEP = max(1, int(os.environ.get("BACKUP_KEEP", "14")))
BACKUP_MEDIA = os.environ.get("BACKUP_MEDIA", "1") == "1"
BACKUP_FILMS = os.environ.get("BACKUP_FILMS", "0") == "1"
BACKUP_STATUS = DATA / "sauvegarde.json"
_backup_lock = threading.Lock()


def backup_status() -> dict:
    try:
        return json.loads(BACKUP_STATUS.read_text())
    except (OSError, ValueError):
        return {}


def _mirror(src: Path, dst: Path, skip: tuple = ()) -> tuple:
    """Copie les fichiers nouveaux ou modifiés. Ne supprime jamais rien dans la sauvegarde."""
    copied = total = 0
    if not src.exists():
        return copied, total
    for f in src.rglob("*"):
        if not f.is_file() or f.name.startswith(".") or f.name.endswith(".partiel"):
            continue
        if any(part in skip for part in f.relative_to(src).parts[:2]):
            continue
        total += 1
        target = dst / f.relative_to(src)
        st = f.stat()
        if target.exists() and target.stat().st_size == st.st_size and target.stat().st_mtime >= st.st_mtime - 2:
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        part = target.with_name(target.name + ".partiel")
        shutil.copy2(f, part)
        part.replace(target)
        copied += 1
    return copied, total


def run_backup(trigger: str = "auto") -> dict:
    if not BACKUP_DIR:
        raise RuntimeError("Aucun dossier de sauvegarde configuré (BACKUP_DIR)")
    if not _backup_lock.acquire(blocking=False):
        raise RuntimeError("Une sauvegarde est déjà en cours")
    started = time.time()
    status = {"started": dt.datetime.now(TZ).isoformat(timespec="seconds"), "trigger": trigger, "running": True}
    BACKUP_STATUS.write_text(json.dumps({**backup_status(), "running": True}))
    try:
        # 1. base de données : copie cohérente à chaud, vérifiée, puis rotation
        dbdir = BACKUP_DIR / "base"
        dbdir.mkdir(parents=True, exist_ok=True)
        name = f"db-{dt.datetime.now(TZ).strftime('%Y%m%d-%H%M%S')}.sqlite"
        part = dbdir / (name + ".partiel")
        with db() as src:
            dst = sqlite3.connect(part)
            src.backup(dst)
            ok = dst.execute("PRAGMA integrity_check").fetchone()[0]
            dst.close()
        if ok != "ok":
            part.unlink(missing_ok=True)
            raise RuntimeError(f"copie de la base corrompue ({ok})")
        part.replace(dbdir / name)
        for old in sorted(dbdir.glob("db-*.sqlite"))[:-BACKUP_KEEP]:
            old.unlink(missing_ok=True)
        # 2. réglages et polices
        shutil.copy2(DATA / ".secret", BACKUP_DIR / "base" / "secret") if (DATA / ".secret").exists() else None
        f_copied, _ = _mirror(USER_FONTS, BACKUP_DIR / "polices")
        # 3. médias
        copied, total = 0, 0
        if BACKUP_MEDIA:
            skip = (".cache", "corbeille") + (() if BACKUP_FILMS else ("exports",))
            for user_dir in sorted(MEDIA.iterdir()):
                if user_dir.is_dir() and user_dir.name not in RESERVED_NAMES:
                    c, t = _mirror(user_dir, BACKUP_DIR / "medias" / user_dir.name,
                                   skip=(".cache", "corbeille") + (() if BACKUP_FILMS else ("exports",)))
                    copied, total = copied + c, total + t
            del skip
        status.update({"ok": True, "error": "", "db_file": name, "files_copied": copied + f_copied,
                       "files_total": total, "seconds": round(time.time() - started, 1)})
        print(f"[sauvegarde] terminée : base + {copied} fichier(s) copié(s) sur {total}", flush=True)
    except Exception as e:  # noqa: BLE001
        status.update({"ok": False, "error": str(e)[:300], "seconds": round(time.time() - started, 1)})
        print(f"[sauvegarde] ÉCHEC : {e}", flush=True)
    finally:
        status["running"] = False
        status["finished"] = dt.datetime.now(TZ).isoformat(timespec="seconds")
        prev = backup_status()
        if status.get("ok"):
            status["last_success"] = status["finished"]
        else:
            status["last_success"] = prev.get("last_success", "")
        BACKUP_STATUS.write_text(json.dumps(status))
        _backup_lock.release()
    return status


_st = backup_status()
if _st.get("running"):
    _st["running"] = False
    BACKUP_STATUS.write_text(json.dumps(_st))


def backup_loop():
    while True:
        try:
            now = dt.datetime.now(TZ)
            last = backup_status().get("last_success", "")
            if BACKUP_DIR and now.strftime("%H:%M") >= BACKUP_TIME and not last.startswith(now.date().isoformat()):
                st = backup_status()
                # après un échec, on réessaie au plus toutes les heures
                if st.get("ok", True) or time.time() - dt.datetime.fromisoformat(st.get("finished", "2000-01-01T00:00:00+00:00")).timestamp() > 3600:
                    run_backup("auto")
        except Exception as e:  # noqa: BLE001
            print(f"[sauvegarde] erreur : {e}", flush=True)
        time.sleep(60)


if BACKUP_DIR:
    try:
        BACKUP_DIR.mkdir(parents=True, exist_ok=True)
        if MEDIA.resolve() == BACKUP_DIR.resolve() or BACKUP_DIR.resolve().is_relative_to(MEDIA.resolve()):
            print("[sauvegarde] ATTENTION : BACKUP_DIR est dans MEDIA_DIR, ce n'est pas une vraie sauvegarde", flush=True)
    except OSError as e:
        print(f"[sauvegarde] dossier inaccessible : {e}", flush=True)
    threading.Thread(target=backup_loop, daemon=True).start()


def public_backup_info() -> dict:
    st = backup_status()
    return {"configured": bool(BACKUP_DIR), "last_success": st.get("last_success", ""), "ok": st.get("ok"),
            "running": st.get("running", False)}


# ---------------------------------------------------------------- rappels (ntfy)
class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


_opener = urllib.request.build_opener(_NoRedirect)


def check_ntfy_url(url: str):
    u = urllib.parse.urlparse(url)
    if u.scheme not in ("http", "https") or not u.hostname or u.username or u.password:
        raise ValueError("adresse invalide")
    if ALLOW_PRIVATE_NTFY:
        return
    for info in socket.getaddrinfo(u.hostname, u.port or (443 if u.scheme == "https" else 80)):
        ip = ipaddress.ip_address(info[4][0])
        if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_reserved or ip.is_multicast:
            raise ValueError("adresse du réseau local refusée (mets ALLOW_PRIVATE_NTFY=1 si ton ntfy est chez toi)")


def notify(url: str, message: str):
    check_ntfy_url(url)
    req = urllib.request.Request(url, data=message.encode("utf-8"), method="POST")
    req.add_header("Tags", "movie_camera")
    req.add_header("Title", "Une seconde par jour")
    if APP_URL:
        req.add_header("Click", APP_URL)
    _opener.open(req, timeout=10).read(1024)


def reminder_loop():
    """Plusieurs rappels par jour possibles ; chacun n'est envoyé que si la seconde du jour manque."""
    while True:
        try:
            now = dt.datetime.now(TZ)
            d, hhmm = now.date().isoformat(), now.strftime("%H:%M")
            with db() as con:
                rows = con.execute("SELECT s.* FROM settings s JOIN users u ON u.username = s.user "
                                   "WHERE s.ntfy_url != '' AND u.disabled = 0").fetchall()
            for s in rows:
                times = reminders_of(dict(s))
                sent_day, _, sent = (s["last_reminded"] or "").partition("|")
                sent = set(sent.split(",")) if sent_day == d and sent else set()
                due = [t for t in times if t <= hhmm and t not in sent]
                if not due:
                    continue
                with db() as con:
                    has = con.execute("SELECT 1 FROM items WHERE user=? AND day=? AND chosen=1", (s["user"], d)).fetchone()
                if not has:
                    st = streaks(s["user"])["streak"]
                    last = due[-1] == times[-1]
                    if st:
                        msg = (f"🔥 Dernière chance : {st} jour{'s' if st > 1 else ''} d'affilée, ne casse pas ta série !"
                               if last and len(times) > 1 else
                               f"🔥 {st} jour{'s' if st > 1 else ''} d'affilée : ajoute ta seconde d'aujourd'hui !")
                    else:
                        msg = "Tu n'as pas encore ajouté ta seconde d'aujourd'hui 🎬"
                    try:
                        notify(s["ntfy_url"], msg)
                    except Exception as e:  # noqa: BLE001
                        print(f"[rappel] échec pour {s['user']} : {e}", flush=True)
                sent |= set(due)
                with db() as con:
                    con.execute("UPDATE settings SET last_reminded=? WHERE user=?", (f"{d}|{','.join(sorted(sent))}", s["user"]))
        except Exception as e:  # noqa: BLE001
            print(f"[rappel] erreur : {e}", flush=True)
        time.sleep(60)


threading.Thread(target=reminder_loop, daemon=True).start()

# ---------------------------------------------------------------- API
app = FastAPI(title="Une seconde par jour", docs_url=None, redoc_url=None, openapi_url=None)
process_slots = threading.BoundedSemaphore(2)  # 2 vidéos traitées en même temps au maximum

CSP = ("default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; "
       "media-src 'self' blob:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; "
       "form-action 'self'; frame-ancestors 'none'")


class SecurityMiddleware:
    """En-têtes de sécurité, contrôle d'origine (CSRF) et taille maximale des envois."""

    def __init__(self, inner):
        self.inner = inner

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            return await self.inner(scope, receive, send)
        headers = {k.decode().lower(): v.decode() for k, v in scope["headers"]}
        method, path = scope["method"], scope["path"]

        async def reply(status: int, detail: str):
            body = json.dumps({"detail": detail}).encode()
            await send({"type": "http.response.start", "status": status,
                        "headers": [(b"content-type", b"application/json"), (b"content-length", str(len(body)).encode()),
                                    (b"cache-control", b"no-store"), (b"x-content-type-options", b"nosniff")]})
            await send({"type": "http.response.body", "body": body})

        # verrou général : toute route /api ou /media exige une session valide, sauf la connexion
        if (path.startswith(("/api/", "/media/")) or path == "/api") and path not in PUBLIC_PATHS:
            from http.cookies import SimpleCookie
            jar = SimpleCookie()
            try:
                jar.load(headers.get("cookie", ""))
            except Exception:  # noqa: BLE001
                pass
            raw = jar[COOKIE].value if COOKIE in jar else ""
            row = await asyncio.to_thread(user_from_cookie, raw) if raw else None
            if not row and headers.get("authorization"):
                row = await asyncio.to_thread(user_from_device, headers["authorization"])
            if not row:
                return await reply(401, "Non connecté")
            if path.startswith("/api/admin/") and row["role"] != "admin":
                return await reply(403, "Réservé aux administrateurs")
        bearer_only = headers.get("authorization", "").lower().startswith("bearer ") and COOKIE not in headers.get("cookie", "")
        if method not in ("GET", "HEAD", "OPTIONS") and not bearer_only:  # le CSRF ne concerne que les cookies
            origin = headers.get("origin")
            if origin and urllib.parse.urlparse(origin).netloc != headers.get("host"):
                return await reply(403, "Origine refusée")
            if path.startswith("/api/") and not origin and "application/json" not in headers.get("content-type", "") \
                    and headers.get("x-requested-with") != "une-seconde":
                return await reply(403, "Requête refusée")
        limit = (MAX_FONT_MB if path == "/api/fonts" else MAX_MUSIC_MB if path == "/api/music" else MAX_VIDEO_MB) * 1024 * 1024 + 1024 * 1024
        try:
            if int(headers.get("content-length", "0")) > limit:
                return await reply(413, "Fichier trop gros")
        except ValueError:
            return await reply(400, "Requête invalide")
        received = 0

        async def limited_receive():
            nonlocal received
            msg = await receive()
            if msg["type"] == "http.request":
                received += len(msg.get("body", b""))
                if received > limit:
                    raise HTTPException(413, "Fichier trop gros")
            return msg

        async def secure_send(msg):
            if msg["type"] == "http.response.start":
                extra = [(b"x-content-type-options", b"nosniff"), (b"x-frame-options", b"DENY"),
                         (b"referrer-policy", b"no-referrer"), (b"content-security-policy", CSP.encode()),
                         (b"permissions-policy", b"geolocation=(), microphone=(), camera=()"),
                         (b"cross-origin-opener-policy", b"same-origin")]
                if path.startswith(("/api/", "/media/")):
                    extra.append((b"cache-control", b"private, no-store") if path.startswith("/api/") else (b"vary", b"cookie"))
                else:
                    # interface : le navigateur doit toujours vérifier s'il existe une nouvelle version
                    # (réponse « 304 » très rapide si rien n'a changé)
                    msg["headers"] = [(k, v) for k, v in msg.get("headers", []) if k.lower() != b"cache-control"]
                    extra.append((b"cache-control", b"no-cache"))
                msg["headers"] = list(msg.get("headers", [])) + extra
            await send(msg)

        return await self.inner(scope, limited_receive, secure_send)


def save_upload(file: UploadFile, max_mb: int) -> Path:
    tmp = TMP / uuid.uuid4().hex
    size, limit = 0, max_mb * 1024 * 1024
    with tmp.open("wb") as f:
        while chunk := file.file.read(1024 * 1024):
            size += len(chunk)
            if size > limit:
                f.close()
                tmp.unlink(missing_ok=True)
                raise HTTPException(413, f"Fichier trop gros (maximum {max_mb} Mo)")
            f.write(chunk)
    if size == 0:
        tmp.unlink(missing_ok=True)
        raise HTTPException(400, "Fichier vide")
    return tmp


async def read_json(request: Request) -> dict:
    try:
        body = await request.json()
        if not isinstance(body, dict):
            raise ValueError
        return body
    except ValueError:
        raise HTTPException(400, "Requête invalide")


_create_lock = asyncio.Lock()


def client_ip(request: Request) -> str:
    return request.client.host if request.client else "?"


@app.post("/api/login")
async def login(request: Request):
    body = await read_json(request)
    user, pwd = str(body.get("username", "")).strip().lower()[:64], str(body.get("password", ""))[:256]
    ip = client_ip(request)
    if login_blocked(ip, user):
        raise HTTPException(429, "Trop de tentatives. Réessaie dans 15 minutes.")
    row = await asyncio.to_thread(user_row, user)
    ok = await asyncio.to_thread(check_password, pwd, row["pw_hash"] if row else DUMMY_HASH)
    if not (ok and row) or row["disabled"]:
        login_failed(ip, user)
        print(f"[connexion] échec pour « {user} » depuis {ip}", flush=True)
        await asyncio.sleep(1)
        raise HTTPException(401, "Identifiant ou mot de passe incorrect" if not (ok and row) else "Compte désactivé")
    login_ok(ip)
    with db() as con:
        con.execute("UPDATE users SET last_login=? WHERE username=?",
                    (dt.datetime.now(TZ).isoformat(timespec="seconds"), user))
    return session_response(user, request, {"user": user})


@app.get("/api/setup")
def setup_needed():
    return {"needed": not users_exist()}


@app.post("/api/setup")
async def setup(request: Request):
    ip = client_ip(request)
    if login_blocked(ip, "__setup__"):
        raise HTTPException(429, "Trop de tentatives. Réessaie dans 15 minutes.")
    body = await read_json(request)
    if users_exist():
        raise HTTPException(409, "L'installation est déjà faite")
    code = SETUP_FILE.read_text().strip() if SETUP_FILE.exists() else ""
    given = str(body.get("code", "")).strip().upper()
    if not code or not hmac.compare_digest(given.encode(), code.encode()):
        login_failed(ip, "__setup__")
        await asyncio.sleep(1)
        raise HTTPException(403, "Code d'installation incorrect (il est affiché dans les logs du conteneur)")
    name = validate_username(body.get("username"))
    pwd = validate_password(body.get("password"), name)
    async with _create_lock:
        if users_exist():
            raise HTTPException(409, "L'installation est déjà faite")
        await asyncio.to_thread(create_user, name, pwd, "admin")
    SETUP_FILE.unlink(missing_ok=True)
    print(f"[installation] compte administrateur « {name} » créé depuis {ip}", flush=True)
    return session_response(name, request, {"user": name})


# --- invitations et réinitialisations (liens à usage unique)
def _hash_token(t: str) -> str:
    return hashlib.sha256(t.encode()).hexdigest()


def new_token(kind: str, created_by: str, days: int, role: str = "user", username: str = "", note: str = "", value: str = "") -> str:
    t = value or secrets.token_urlsafe(24)
    with db() as con:
        con.execute("INSERT INTO tokens (token_hash, kind, role, username, created_by, created, expires, note) "
                    "VALUES (?,?,?,?,?,?,?,?)",
                    (_hash_token(t), kind, role, username, created_by, dt.datetime.now(TZ).isoformat(timespec="seconds"),
                     int(time.time()) + days * 86400, note[:80]))
    return t


def take_token(t: str, kind: str):
    with db() as con:
        row = con.execute("SELECT * FROM tokens WHERE token_hash=? AND kind=?", (_hash_token(str(t)), kind)).fetchone()
    if not row or row["used"] or row["expires"] < time.time():
        return None
    return row


@app.post("/api/token")
async def check_token(request: Request):
    ip = client_ip(request)
    if login_blocked(ip, "__token__"):
        raise HTTPException(429, "Trop de tentatives. Réessaie dans 15 minutes.")
    body = await read_json(request)
    row = take_token(body.get("token", ""), str(body.get("kind", "")))
    if not row:
        login_failed(ip, "__token__")
        raise HTTPException(404, "Lien invalide ou expiré")
    return {"kind": row["kind"], "username": row["username"], "role": row["role"]}


@app.post("/api/register")
async def register(request: Request):
    ip = client_ip(request)
    if login_blocked(ip, "__token__"):
        raise HTTPException(429, "Trop de tentatives. Réessaie dans 15 minutes.")
    body = await read_json(request)
    row = take_token(body.get("token", ""), "invite")
    if not row:
        login_failed(ip, "__token__")
        raise HTTPException(404, "Invitation invalide ou expirée")
    name = validate_username(body.get("username"))
    pwd = validate_password(body.get("password"), name)
    async with _create_lock:
        if user_row(name):
            raise HTTPException(409, "Cet identifiant est déjà pris")
        with db() as con:
            cur = con.execute("UPDATE tokens SET used=1 WHERE token_hash=? AND used=0", (row["token_hash"],))
            if cur.rowcount != 1:
                raise HTTPException(404, "Invitation déjà utilisée")
        await asyncio.to_thread(create_user, name, pwd, row["role"])
    print(f"[compte] « {name} » créé par invitation de « {row['created_by']} »", flush=True)
    return session_response(name, request, {"user": name})


@app.post("/api/reset")
async def reset_password(request: Request):
    ip = client_ip(request)
    if login_blocked(ip, "__token__"):
        raise HTTPException(429, "Trop de tentatives. Réessaie dans 15 minutes.")
    body = await read_json(request)
    row = take_token(body.get("token", ""), "reset")
    if not row or not user_row(row["username"]):
        login_failed(ip, "__token__")
        raise HTTPException(404, "Lien invalide ou expiré")
    pwd = validate_password(body.get("password"), row["username"])
    h = await asyncio.to_thread(hash_password, pwd)
    with db() as con:
        cur = con.execute("UPDATE tokens SET used=1 WHERE token_hash=? AND used=0", (row["token_hash"],))
        if cur.rowcount != 1:
            raise HTTPException(404, "Lien déjà utilisé")
        con.execute("UPDATE users SET pw_hash=?, session_gen=session_gen+1 WHERE username=?", (h, row["username"]))
    return session_response(row["username"], request, {"user": row["username"]})


@app.post("/api/account/password")
async def change_password(request: Request):
    user = current_user(request)
    body = await read_json(request)
    row = user_row(user)
    if not await asyncio.to_thread(check_password, str(body.get("current", "")), row["pw_hash"]):
        await asyncio.sleep(1)
        raise HTTPException(403, "Mot de passe actuel incorrect")
    h = await asyncio.to_thread(hash_password, validate_password(body.get("new"), user))
    with db() as con:
        con.execute("UPDATE users SET pw_hash=?, session_gen=session_gen+1 WHERE username=?", (h, user))
    return session_response(user, request, {"ok": True})


@app.post("/api/logout-all")
def logout_all(request: Request):
    user = current_user(request)
    with db() as con:
        con.execute("UPDATE users SET session_gen=session_gen+1 WHERE username=?", (user,))
    resp = JSONResponse({"ok": True})
    resp.delete_cookie(COOKIE)
    return resp


@app.get("/api/account/archive")
def account_archive(request: Request):
    """Télécharge tout son journal, au format ouvert, dans un zip."""
    import zipfile
    from starlette.background import BackgroundTask
    user = current_user(request)
    root = jroot(user)
    out = TMP / f"archive-{uuid.uuid4().hex}.zip"
    with zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as z:
        for f in sorted(root.rglob("*")) if root.exists() else []:
            rel = f.relative_to(root)
            if f.is_file() and rel.parts[0] not in (".cache", "corbeille", "exports") and not f.name.endswith(".partiel"):
                z.write(f, f"{JOURNAL_NAME}/{rel.as_posix()}")
    return FileResponse(out, filename=f"une-seconde-{user}-{today().isoformat()}.zip", media_type="application/zip",
                        background=BackgroundTask(lambda: out.unlink(missing_ok=True)))


@app.get("/api/admin/backup")
def admin_backup(request: Request):
    require_admin(request)
    st = backup_status()
    db_files = sorted((BACKUP_DIR / "base").glob("db-*.sqlite")) if BACKUP_DIR and (BACKUP_DIR / "base").exists() else []
    return {**st, "configured": bool(BACKUP_DIR), "time": BACKUP_TIME, "keep": BACKUP_KEEP, "media": BACKUP_MEDIA,
            "films": BACKUP_FILMS, "copies": len(db_files), "media_dir_separate": MEDIA != DATA}


@app.post("/api/admin/backup")
def admin_backup_now(request: Request):
    admin = require_admin(request)
    if not BACKUP_DIR:
        raise HTTPException(400, "Aucun dossier de sauvegarde configuré (BACKUP_DIR dans le compose)")
    if backup_status().get("running") and _backup_lock.locked():
        raise HTTPException(409, "Une sauvegarde est déjà en cours")
    threading.Thread(target=lambda: run_backup(f"manuel ({admin})"), daemon=True).start()
    return {"ok": True}


# --- administration (rôle admin vérifié par le middleware ET ici)
def dir_size(path: Path) -> int:
    return sum(f.stat().st_size for f in path.rglob("*") if f.is_file()) if path.exists() else 0


def user_storage(name: str) -> int:
    return dir_size(MEDIA / name)


@app.get("/api/admin/users")
def admin_users(request: Request):
    require_admin(request)
    with db() as con:
        rows = con.execute("SELECT username, role, disabled, created, last_login FROM users ORDER BY created").fetchall()
        out = []
        for r in rows:
            n = con.execute("SELECT COUNT(*), MAX(day) FROM items WHERE user=? AND chosen=1", (r["username"],)).fetchone()
            out.append({**dict(r), "clips": n[0], "last_clip": n[1], "storage": user_storage(r["username"])})
        invites = [dict(t) for t in con.execute(
            "SELECT token_hash, kind, role, username, created_by, created, expires, note FROM tokens "
            "WHERE used=0 AND expires>? ORDER BY created DESC", (int(time.time()),))]
    for t in invites:
        t["id"] = t.pop("token_hash")[:16]
    return {"users": out, "tokens": invites}


@app.post("/api/admin/invites")
async def admin_invite(request: Request):
    admin = require_admin(request)
    body = await read_json(request)
    role = body.get("role", "user")
    if role not in ("user", "admin"):
        raise HTTPException(400, "Rôle invalide")
    days = max(1, min(30, int(body.get("days", 7) or 7)))
    t = new_token("invite", admin, days, role=role, note=str(body.get("note", "")))
    print(f"[admin] « {admin} » a créé une invitation ({role}, {days} j)", flush=True)
    return {"token": t, "days": days}


@app.delete("/api/admin/tokens/{tid}")
def admin_revoke(request: Request, tid: str):
    require_admin(request)
    if len(tid) != 16 or not all(c in "0123456789abcdef" for c in tid):
        raise HTTPException(400, "Identifiant invalide")
    with db() as con:
        con.execute("DELETE FROM tokens WHERE substr(token_hash, 1, 16)=? AND used=0", (tid,))
    return {"ok": True}


def _admins_left(con, excluding: str) -> int:
    return con.execute("SELECT COUNT(*) FROM users WHERE role='admin' AND disabled=0 AND username!=?",
                       (excluding,)).fetchone()[0]


@app.put("/api/admin/users/{name}")
async def admin_update(request: Request, name: str):
    admin = require_admin(request)
    body = await read_json(request)
    with db() as con:
        row = con.execute("SELECT * FROM users WHERE username=?", (name,)).fetchone()
        if not row:
            raise HTTPException(404, "Compte introuvable")
        role = body.get("role", row["role"])
        disabled = 1 if body.get("disabled", bool(row["disabled"])) else 0
        if role not in ("user", "admin"):
            raise HTTPException(400, "Rôle invalide")
        if (role != "admin" or disabled) and row["role"] == "admin" and _admins_left(con, name) == 0:
            raise HTTPException(400, "Il doit rester au moins un administrateur actif")
        con.execute("UPDATE users SET role=?, disabled=?, session_gen=session_gen+? WHERE username=?",
                    (role, disabled, 1 if disabled else 0, name))
    print(f"[admin] « {admin} » a modifié « {name} » (rôle {role}, désactivé {disabled})", flush=True)
    return {"ok": True}


@app.post("/api/admin/users/{name}/reset")
def admin_reset_link(request: Request, name: str):
    admin = require_admin(request)
    if not user_row(name):
        raise HTTPException(404, "Compte introuvable")
    t = new_token("reset", admin, 2, username=name)
    print(f"[admin] « {admin} » a créé un lien de réinitialisation pour « {name} »", flush=True)
    return {"token": t, "days": 2}


@app.delete("/api/admin/users/{name}")
async def admin_delete(request: Request, name: str):
    admin = require_admin(request)
    body = await read_json(request)
    if body.get("confirm") != name:
        raise HTTPException(400, "Confirmation incorrecte")
    if name == admin:
        raise HTTPException(400, "Tu ne peux pas supprimer ton propre compte")
    with db() as con:
        row = con.execute("SELECT role FROM users WHERE username=?", (name,)).fetchone()
        if not row:
            raise HTTPException(404, "Compte introuvable")
        if con.execute("SELECT COUNT(*) FROM films WHERE user=? AND status IN ('en attente','en cours')",
                       (name,)).fetchone()[0]:
            raise HTTPException(409, "Un export de ce compte est en cours, réessaie après")
        for table in ("clips", "items", "days", "settings", "films", "music"):
            con.execute(f"DELETE FROM {table} WHERE user=?", (name,))
        con.execute("DELETE FROM tokens WHERE username=?", (name,))
        con.execute("DELETE FROM devices WHERE user=?", (name,))
        con.execute("DELETE FROM deleted_clips WHERE user=?", (name,))
        con.execute("DELETE FROM users WHERE username=?", (name,))
    shutil.rmtree(MEDIA / name, ignore_errors=True)
    if BACKUP_DIR:
        shutil.rmtree(BACKUP_DIR / "medias" / name, ignore_errors=True)
    print(f"[admin] « {admin} » a supprimé le compte « {name} » et ses données (sauvegardes comprises)", flush=True)
    return {"ok": True}


@app.post("/api/logout")
def logout():
    resp = JSONResponse({"ok": True})
    resp.delete_cookie(COOKIE)
    return resp


@app.get("/api/me")
def me(request: Request):
    user = current_user(request)
    st = streaks(user)
    s = settings_for(user)
    return {"user": user, "role": user_row(user)["role"], "today": today().isoformat(),
            "clip_duration": s["clip_duration"], "film_formats": formats_of(s), "milestones": MILESTONES,
            "onboarded": bool(s["onboarded"]),
            "storage": user_storage(user),
            "backup": public_backup_info(), **st}


def day_summary(user: str, day: str) -> dict:
    """Ce que l'interface a besoin de savoir sur un jour."""
    data = load_day(user, day)

    def item_out(it, chosen):
        n = int(it.get("numero", 1))
        f = jpath(user, it["fichier"])
        orig = jpath(user, it["original"]) if it.get("original") else None
        return {"id": f"{day}_{n}", "numero": n, "type": it.get("type", "video"), "chosen": chosen,
                "duration": float(it.get("duree", 1) or 1), "sound": bool(it.get("son", True)),
                "forward": bool(it.get("son_en_avant")), "size": f.stat().st_size if f.exists() else 0,
                "on_server": f.exists(), "sha256": it.get("sha256", ""), "added": it.get("ajoute", ""),
                "shot_at": it.get("date_tournage"), "original": bool(orig and orig.exists()),
                "original_size": orig.stat().st_size if orig and orig.exists() else 0, "v": it.get("sha256", "")[:12],
                "crop": clean_crop(it.get("cadrage")), "start": float(it.get("debut", 0) or 0),
                "fit": it.get("adaptation") if it.get("adaptation") in FILM_FITS else None,
                "rotation": int(it.get("rotation", 0) or 0), "client_id": it.get("client_id", ""),
                "motion": it.get("mouvement", "")}
    return {"day": day, "caption": data.get("legende") or "", "modified": data.get("modifie", ""),
            "chosen": item_out(data["choisi"], True) if data.get("choisi") else None,
            "reserve": [item_out(i, False) for i in data.get("reserve", [])]}


@app.get("/api/clips")
def list_clips(request: Request, start: str, end: str):
    """Un résumé par jour (seconde choisie + nombre d'éléments en réserve)."""
    user = current_user(request)
    start, end = parse_day(start).isoformat(), parse_day(end).isoformat()
    with db() as con:
        rows = con.execute(
            "SELECT i.*, d.caption, (SELECT COUNT(*) FROM items r WHERE r.user=i.user AND r.day=i.day AND r.chosen=0) AS reserve "
            "FROM days d LEFT JOIN items i ON i.user=d.user AND i.day=d.day AND i.chosen=1 "
            "WHERE d.user=? AND d.day BETWEEN ? AND ? ORDER BY d.day", (user, start, end)).fetchall()
        orphan = con.execute("SELECT day, COUNT(*) AS n FROM items WHERE user=? AND day BETWEEN ? AND ? GROUP BY day "
                             "HAVING SUM(chosen)=0", (user, start, end)).fetchall()
    out = []
    for r in rows:
        if r["id"] is None:
            continue
        f = jpath(user, r["file"])
        out.append({"day": r["day"], "id": r["id"], "type": r["kind"], "v": (r["sha256"] or "")[:12],
                    "duration": r["duration"], "caption": r["caption"] or "", "forward": bool(r["forward"]),
                    "sound": bool(r["sound"]), "on_server": f.exists(), "size": f.stat().st_size if f.exists() else 0,
                    "reserve": r["reserve"], "fit": r["fit"] or None,
                    "crop": clean_crop(json.loads(r["crop"])) if r["crop"] else None})
    # jours qui n'ont que de la réserve (aucune seconde choisie)
    have = {o["day"] for o in out}
    out += [{"day": o["day"], "id": None, "type": None, "reserve": o["n"]} for o in orphan if o["day"] not in have]
    return sorted(out, key=lambda x: x["day"])


@app.get("/api/days/{day}")
def get_day(request: Request, day: str):
    user = current_user(request)
    return day_summary(user, parse_day(day).isoformat())


@app.put("/api/days/{day}")
async def update_day(request: Request, day: str):
    """Modifie la légende du jour."""
    user = current_user(request)
    d = parse_day(day).isoformat()
    body = await read_json(request)
    caption = " ".join(str(body.get("caption", "")).split())[:120]
    with _journal_locks[user]:
        data = load_day(user, d)
        if not all_items(data):
            raise HTTPException(404, "Aucune seconde ce jour-là")
        data["legende"] = caption
        save_day(user, d, data)
    return day_summary(user, d)


@app.post("/api/clips")
def add_clip(request: Request, file: UploadFile = File(...), day: str = Form(...), start: float = Form(0),
             duration: float | None = Form(None), rotation: int = Form(0), keep_audio: bool = Form(True),
             client_id: str = Form(""), if_absent: bool = Form(False), placement: str = Form("auto"),
             caption: str = Form(""), forward: bool = Form(False), crop: str = Form(""), fit: str = Form(""),
             motion: str = Form("")):
    """Ajoute une vidéo ou une photo à un jour. Par défaut, elle devient LA seconde du jour :
    s'il y en avait déjà une, l'ancienne part à la corbeille (30 jours). « reserve » reste possible via l'API."""
    user = current_user(request)
    d = parse_day(day).isoformat()
    if duration is None:
        duration = float(settings_for(user)["clip_duration"] or 1)
    client_id = "".join(c for c in client_id if c.isalnum() or c in "-_")[:64]
    if placement not in ("auto", "choisi", "reserve"):
        raise HTTPException(400, "Placement invalide")
    data = load_day(user, d)
    if client_id:
        dup = next((i for i in all_items(data) if i.get("client_id") == client_id), None)
        if dup:  # même envoi déjà reçu (réseau coupé pendant la réponse) : on ne refait rien
            return {**day_summary(user, d), "duplicate": True, "streak": streaks(user)["streak"]}
    if data.get("choisi") and if_absent and placement != "reserve":
        raise HTTPException(409, "Ce jour a déjà une seconde sur le serveur")
    if parse_day(day) > today():
        raise HTTPException(400, "Impossible d'ajouter une seconde dans le futur")
    if rotation not in ROTATIONS:
        raise HTTPException(400, "Rotation invalide")
    if not (math.isfinite(start) and math.isfinite(duration)) or start > 86400:
        raise HTTPException(400, "Valeur invalide")
    duration = round(max(0.5, min(10.0, duration)), 2)
    tmp = save_upload(file, MAX_VIDEO_MB)
    try:
        fmt = sniff(tmp, "media")
    except BadMedia:
        tmp.unlink(missing_ok=True)
        raise HTTPException(415, "Format non pris en charge (vidéo MP4, MOV, MKV, WebM, AVI, ou photo JPEG, PNG, WebP)")
    kind = "photo" if fmt in PHOTO_FORMATS else "video"
    ensure_journal(user)
    before = streaks(user)
    work = TMP / f"{uuid.uuid4().hex}{'.jpg' if kind == 'photo' else '.mp4'}"
    try:
        with process_slots:
            if kind == "photo":
                shot = make_photo(tmp, work, rotation)
            else:
                shot = shot_date_video(probe(tmp, fmt))
                make_master(tmp, work, max(0.0, start), duration, rotation, keep_audio, fmt)
    except Exception as e:  # noqa: BLE001
        tmp.unlink(missing_ok=True)
        work.unlink(missing_ok=True)
        print(f"[ajout] {user} {d}: {e}", flush=True)
        raise HTTPException(422, "Impossible de lire ce fichier (abîmé ou format non pris en charge)")
    with _journal_locks[user]:
        data = load_day(user, d)
        n = next_number(data)
        chosen = placement in ("auto", "choisi")
        if chosen and data.get("choisi"):  # remplacement : l'ancienne seconde va à la corbeille
            old = data["choisi"]
            to_trash(user, jpath(user, old["fichier"]))
            if old.get("original"):
                to_trash(user, jpath(user, old["original"]))
            data["choisi"] = None
        ext = ".jpg" if kind == "photo" else ".mp4"
        orig_rel = None
        if settings_for(user)["keep_originals"]:
            orig_rel = f"originaux/{d[:4]}/{d}_{n}{PHOTO_FORMATS.get(fmt) or VIDEO_FORMATS[fmt]}"
            jpath(user, orig_rel).parent.mkdir(parents=True, exist_ok=True)
            shutil.move(str(tmp), str(jpath(user, orig_rel)))
        tmp.unlink(missing_ok=True)
        rel = item_rel(d, n, ext, False)
        jpath(user, rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(work), str(jpath(user, rel)))
        item = {"numero": n, "fichier": rel, "type": kind, "duree": duration,
                "son": bool(keep_audio) and kind == "video", "son_en_avant": bool(forward) and kind == "video",
                "sha256": sha256_file(jpath(user, rel)), "taille": jpath(user, rel).stat().st_size,
                "ajoute": now_iso(), "date_tournage": shot, "original": orig_rel,
                "debut": round(max(0.0, start), 3) if kind == "video" else 0, "rotation": rotation, "client_id": client_id}
        try:
            c = clean_crop(json.loads(crop)) if crop else None
        except ValueError:
            c = None
        if c:
            item["cadrage"] = c
        if fit in FILM_FITS:
            item["adaptation"] = fit
        if motion in ("zoom", "defilement", "aucune"):
            item["mouvement"] = motion
        data["reserve"].append(item)
        if chosen:
            swap_in(user, data, item)
        if caption.strip():
            data["legende"] = " ".join(caption.split())[:120]
        save_day(user, d, data)
    after = streaks(user)
    with db() as con:
        con.execute("UPDATE settings SET best_streak=MAX(best_streak, ?) WHERE user=?", (after["best_streak"], user))
    reached = [m for m in MILESTONES if before["streak"] < m <= after["streak"]]
    summary = day_summary(user, d)
    added = next(i for i in ([summary["chosen"]] if summary["chosen"] else []) + summary["reserve"] if i["numero"] == n)
    return {**summary, "item": added, "streak": after["streak"], "milestone": reached[-1] if reached else None,
            "new_best": after["streak"] > before["best_streak"] and after["streak"] > 1,
            # compatibilité avec l'API de synchronisation v1
            "size": added["size"], "sha256": added["sha256"], "on_server": added["on_server"], "original": added["original"]}


@app.post("/api/items/{item_id}/choose")
def choose_item(request: Request, item_id: str):
    """La vidéo/photo de la réserve devient la seconde du jour."""
    user = current_user(request)
    day, n = parse_item_id(item_id)
    with _journal_locks[user]:
        data = load_day(user, day)
        it = find_item(data, n)
        if not it:
            raise HTTPException(404, "Élément introuvable")
        if it is not data.get("choisi"):
            swap_in(user, data, it)
            save_day(user, day, data)
    return day_summary(user, day)


@app.put("/api/items/{item_id}")
async def update_item(request: Request, item_id: str):
    """Réglages d'un élément : son, son mis en avant, durée (photo), cadrage, rotation, moment choisi."""
    user = current_user(request)
    day, n = parse_item_id(item_id)
    body = await read_json(request)
    if "rotate" in body or "start" in body:  # retouches qui refont le fichier de la seconde
        await asyncio.to_thread(redo_item, user, day, n, body)
    with _journal_locks[user]:
        data = load_day(user, day)
        it = find_item(data, n)
        if not it:
            raise HTTPException(404, "Élément introuvable")
        if "fit" in body:
            if body["fit"] in FILM_FITS:
                it["adaptation"] = body["fit"]
            else:
                it.pop("adaptation", None)
        if "crop" in body:
            c = clean_crop(body["crop"])
            if c:
                it["cadrage"] = c
            else:
                it.pop("cadrage", None)
        if "forward" in body:
            it["son_en_avant"] = bool(body["forward"]) and it.get("type") == "video"
        if "sound" in body and it.get("type") == "video":
            it["son"] = bool(body["sound"])
        if "duration" in body and it.get("type") == "photo":
            try:
                it["duree"] = round(max(0.5, min(10.0, float(body["duration"]))), 2)
            except (TypeError, ValueError):
                raise HTTPException(400, "Durée invalide")
        save_day(user, day, data)
    return day_summary(user, day)


def redo_item(user: str, day: str, n: int, body: dict):
    """Tourne la seconde d'un quart de tour, ou recoupe un autre moment depuis la vidéo d'origine."""
    with _journal_locks[user]:
        it = find_item(load_day(user, day), n)
        if not it:
            raise HTTPException(404, "Élément introuvable")
        src = jpath(user, it["fichier"])
        kind, rot_now = it.get("type", "video"), int(it.get("rotation", 0) or 0)
        orig = jpath(user, it["original"]) if it.get("original") else None
    delta = body.get("rotate", 0)
    if delta not in (0, 90, 180, 270):
        raise HTTPException(400, "Rotation invalide")
    new_rot = (rot_now + delta) % 360
    work = TMP / f"{uuid.uuid4().hex}{src.suffix}"
    try:
        with process_slots:
            if "start" in body:
                if kind != "video" or not orig or not orig.exists():
                    raise HTTPException(400, "Pour choisir un autre moment, il faut la vidéo d'origine : choisis à nouveau la vidéo")
                start = float(body["start"])
                if not math.isfinite(start) or not 0 <= start <= 86400:
                    raise HTTPException(400, "Valeur invalide")
                make_master(orig, work, start, float(it.get("duree", 1) or 1), new_rot, bool(it.get("son", True)),
                            sniff(orig, "media"))
            elif delta and kind == "photo":
                from PIL import Image
                with Image.open(src) as im:
                    im.rotate(-delta, expand=True).save(work, "JPEG", quality=92)
            elif delta:
                run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", *FF_SAFE, "-f", "mp4", "-i", str(src),
                     "-vf", ROTATIONS[delta].rstrip(","), "-c:v", "libx264", "-preset", "veryfast", "-crf", "18",
                     "-c:a", "copy", "-movflags", "+faststart", str(work)])
            else:
                return
    except HTTPException:
        raise
    except Exception as e:  # noqa: BLE001
        work.unlink(missing_ok=True)
        print(f"[retouche] {user} {day}: {e}", flush=True)
        raise HTTPException(422, "Impossible de retoucher cette seconde")
    with _journal_locks[user]:
        data = load_day(user, day)
        it = find_item(data, n)
        if not it:
            work.unlink(missing_ok=True)
            raise HTTPException(404, "Élément introuvable")
        dst = jpath(user, it["fichier"])
        shutil.move(str(work), str(dst))
        it.update({"sha256": sha256_file(dst), "taille": dst.stat().st_size, "rotation": new_rot})
        if "start" in body:
            it["debut"] = round(float(body["start"]), 3)
        it["modifie"] = now_iso()
        save_day(user, day, data)


@app.post("/api/items/{item_id}/move")
async def move_item(request: Request, item_id: str):
    """Déplace une vidéo/photo vers un autre jour. Si ce jour a déjà une seconde : refus (409),
    sauf avec {"replace": true} (l'ancienne part à la corbeille)."""
    user = current_user(request)
    day, n = parse_item_id(item_id)
    body = await read_json(request)
    target = parse_day(body.get("day"))
    if target > today():
        raise HTTPException(400, "Impossible de déplacer vers le futur")
    t = target.isoformat()
    if t == day:
        return day_summary(user, day)
    with _journal_locks[user]:
        src, dst = load_day(user, day), load_day(user, t)
        it = find_item(src, n)
        if not it:
            raise HTTPException(404, "Élément introuvable")
        if dst.get("choisi"):
            if not body.get("replace"):
                raise HTTPException(409, "Ce jour a déjà une seconde")
            old = dst["choisi"]
            to_trash(user, jpath(user, old["fichier"]))
            if old.get("original"):
                to_trash(user, jpath(user, old["original"]))
            dst["choisi"] = None
        was_chosen = it is src.get("choisi")
        if was_chosen:
            src["choisi"] = None
        else:
            src["reserve"] = [i for i in src["reserve"] if i is not it]
        new_n = next_number(dst)
        ext = Path(it["fichier"]).suffix
        rel = item_rel(t, new_n, ext, False)
        jpath(user, rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(jpath(user, it["fichier"])), str(jpath(user, rel)))
        if it.get("original") and jpath(user, it["original"]).exists():
            orel = f"originaux/{t[:4]}/{t}_{new_n}{Path(it['original']).suffix}"
            jpath(user, orel).parent.mkdir(parents=True, exist_ok=True)
            shutil.move(str(jpath(user, it["original"])), str(jpath(user, orel)))
            it["original"] = orel
        it.update({"numero": new_n, "fichier": rel})
        dst["reserve"].append(it)
        if not dst.get("choisi"):
            swap_in(user, dst, it)
        if was_chosen and src["reserve"]:  # le jour d'origine garde une seconde si possible
            swap_in(user, src, src["reserve"][0])
        save_day(user, t, dst)
        save_day(user, day, src)
    return {"from": day_summary(user, day), "to": day_summary(user, t)}


@app.delete("/api/items/{item_id}")
def delete_item(request: Request, item_id: str):
    """Envoie une vidéo/photo à la corbeille (30 jours)."""
    user = current_user(request)
    day, n = parse_item_id(item_id)
    with _journal_locks[user]:
        data = load_day(user, day)
        it = find_item(data, n)
        if not it:
            raise HTTPException(404, "Élément introuvable")
        was_chosen = it is data.get("choisi")
        to_trash(user, jpath(user, it["fichier"]))
        if it.get("original"):
            to_trash(user, jpath(user, it["original"]))
        if was_chosen:
            data["choisi"] = None
            if data["reserve"]:
                swap_in(user, data, data["reserve"][0])
        else:
            data["reserve"] = [i for i in data["reserve"] if i is not it]
        save_day(user, day, data)
    return day_summary(user, day)


@app.delete("/api/clips/{day}")
def delete_clip(request: Request, day: str):
    """Supprime tout un jour (seconde choisie et réserve) : tout part à la corbeille."""
    user, d = current_user(request), parse_day(day).isoformat()
    with _journal_locks[user]:
        data = load_day(user, d)
        for it in all_items(data):
            to_trash(user, jpath(user, it["fichier"]))
            if it.get("original"):
                to_trash(user, jpath(user, it["original"]))
        data["choisi"], data["reserve"] = None, []
        save_day(user, d, data)
    return {"ok": True}


def _item_for(user: str, day: str, n: int | None) -> dict:
    data = load_day(user, day)
    it = data.get("choisi") if n is None else find_item(data, n)
    if not it:
        raise HTTPException(404)
    return it


MEDIA_TYPES = {".mp4": "video/mp4", ".jpg": "image/jpeg"}


@app.get("/media/clip/{day}.{ext}")
def clip_file(request: Request, day: str, ext: str):
    """Seconde choisie d'un jour : .mp4 (vidéo), .jpg (miniature), .photo (photo choisie)."""
    user = current_user(request)
    it = _item_for(user, parse_day(day).isoformat(), None)
    if ext == "jpg":
        f = thumb_for(user, it)
    elif ext in ("mp4", "photo"):
        f = jpath(user, it["fichier"])
    else:
        raise HTTPException(404)
    if not f.exists():
        raise HTTPException(404)
    return FileResponse(f, media_type=MEDIA_TYPES.get(f.suffix), headers={"Cache-Control": "private, max-age=31536000"})


@app.get("/media/item/{item_id}")
def item_file(request: Request, item_id: str, thumb: int = 0):
    user = current_user(request)
    day, n = parse_item_id(item_id)
    it = _item_for(user, day, n)
    f = thumb_for(user, it) if thumb else jpath(user, it["fichier"])
    if not f.exists():
        raise HTTPException(404)
    return FileResponse(f, media_type=MEDIA_TYPES.get(f.suffix), headers={"Cache-Control": "private, max-age=31536000"})


@app.get("/media/original/{item_id}")
def original_file(request: Request, item_id: str):
    user = current_user(request)
    if "_" not in item_id:  # ancienne adresse : /media/original/AAAA-MM-JJ
        it = _item_for(user, parse_day(item_id).isoformat(), None)
    else:
        day, n = parse_item_id(item_id)
        it = _item_for(user, day, n)
    if not it.get("original") or not jpath(user, it["original"]).exists():
        raise HTTPException(404)
    f = jpath(user, it["original"])
    if request.query_params.get("view"):  # lecture dans l'éditeur (pas de téléchargement)
        mt = {".mp4": "video/mp4", ".m4v": "video/mp4", ".mov": "video/quicktime", ".webm": "video/webm",
              ".mkv": "video/x-matroska", ".jpg": "image/jpeg", ".png": "image/png", ".webp": "image/webp"}
        return FileResponse(f, media_type=mt.get(f.suffix.lower(), "application/octet-stream"),
                            headers={"Cache-Control": "private, max-age=3600"})
    return FileResponse(f, filename=f.name, media_type="application/octet-stream")


@app.delete("/api/account")
async def delete_own_account(request: Request):
    """RGPD : chacun peut supprimer son compte et toutes ses données."""
    user = current_user(request)
    body = await read_json(request)
    row = user_row(user)
    if not await asyncio.to_thread(check_password, str(body.get("password", "")), row["pw_hash"]):
        await asyncio.sleep(1)
        raise HTTPException(403, "Mot de passe incorrect")
    with db() as con:
        if row["role"] == "admin" and _admins_left(con, user) == 0 and \
                con.execute("SELECT COUNT(*) FROM users WHERE username!=?", (user,)).fetchone()[0] > 0:
            raise HTTPException(400, "Tu es le dernier administrateur : nomme quelqu'un d'autre administrateur avant")
        if con.execute("SELECT COUNT(*) FROM films WHERE user=? AND status IN ('en attente','en cours')",
                       (user,)).fetchone()[0]:
            raise HTTPException(409, "Un export est en cours, réessaie après")
        for table in ("clips", "items", "days", "settings", "films", "music"):
            con.execute(f"DELETE FROM {table} WHERE user=?", (user,))
        con.execute("DELETE FROM tokens WHERE username=?", (user,))
        con.execute("DELETE FROM devices WHERE user=?", (user,))
        con.execute("DELETE FROM deleted_clips WHERE user=?", (user,))
        con.execute("DELETE FROM users WHERE username=?", (user,))
    shutil.rmtree(MEDIA / user, ignore_errors=True)
    if BACKUP_DIR:
        shutil.rmtree(BACKUP_DIR / "medias" / user, ignore_errors=True)
    print(f"[compte] « {user} » a supprimé son compte et ses données", flush=True)
    resp = JSONResponse({"ok": True})
    resp.delete_cookie(COOKIE)
    return resp


@app.post("/api/admin/rescan")
def admin_rescan(request: Request):
    """Relit les dossiers des journaux (après une copie ou une synchronisation faite à la main)."""
    require_admin(request)
    total = 0
    with db() as con:
        users = [r["username"] for r in con.execute("SELECT username FROM users")]
    for u in users:
        with _journal_locks[u]:
            total += reindex_user(u)
    return {"days": total}


# --- appli mobile : appairage par QR code, appareils, synchronisation
@app.get("/api/ping")
def ping():
    """Permet à l'appli de savoir si elle est « à la maison » (serveur joignable)."""
    return {"app": "une-seconde", "api": API_VERSION}


def server_url(request: Request) -> str:
    if LOCAL_URL:
        return LOCAL_URL
    proto = request.headers.get("x-forwarded-proto", request.url.scheme)
    return f"{proto}://{request.headers.get('host', request.url.netloc)}"


@app.post("/api/devices/pair")
def pair_device(request: Request):
    user = current_user(request)
    # code court, facile à recopier (sans 0/O ni 1/I) : valable 10 minutes, une seule fois, essais limités
    alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    short = "".join(secrets.choice(alphabet) for _ in range(8))
    code = new_token("pair", user, 1, username=user, value=f"{short[:4]}-{short[4:]}")
    with db() as con:  # validité réduite à 10 minutes
        con.execute("UPDATE tokens SET expires=? WHERE token_hash=?", (int(time.time()) + 600, _hash_token(code)))
    payload = json.dumps({"app": "une-seconde", "server": server_url(request), "code": code}, separators=(",", ":"))
    import segno
    import io
    buf = io.BytesIO()
    segno.make(payload, error="m").save(buf, kind="svg", scale=6, border=2, dark="#000", light="#fff", xmldecl=False,
                                         svgns=True)
    return {"server": server_url(request), "code": code, "expires_in": 600,
            "qr_svg": buf.getvalue().decode()}


@app.post("/api/devices/claim")
async def claim_device(request: Request):
    ip = client_ip(request)
    if login_blocked(ip, "__token__"):
        raise HTTPException(429, "Trop de tentatives. Réessaie dans 15 minutes.")
    body = await read_json(request)
    raw = str(body.get("code", "")).strip()
    if len(raw.replace("-", "").replace(" ", "")) == 8:  # code court : majuscules, tiret remis à sa place
        c = raw.replace("-", "").replace(" ", "").upper()
        raw = f"{c[:4]}-{c[4:]}"
    row = take_token(raw, "pair")
    if not row:
        login_failed(ip, "__token__")
        raise HTTPException(404, "Code invalide ou expiré : génère un nouveau QR code")
    with db() as con:
        if con.execute("UPDATE tokens SET used=1 WHERE token_hash=? AND used=0", (row["token_hash"],)).rowcount != 1:
            raise HTTPException(404, "Code déjà utilisé")
        token = secrets.token_urlsafe(32)
        did = uuid.uuid4().hex[:12]
        name = str(body.get("name") or "Téléphone")[:60]
        con.execute("INSERT INTO devices (id, user, name, token_hash, created) VALUES (?,?,?,?,?)",
                    (did, row["username"], name, hashlib.sha256(token.encode()).hexdigest(),
                     dt.datetime.now(TZ).isoformat(timespec="seconds")))
    print(f"[appareil] « {name} » connecté au compte « {row['username']} »", flush=True)
    return {"token": token, "device_id": did, "user": row["username"], "api": API_VERSION}


@app.get("/api/devices")
def list_devices(request: Request):
    user = current_user(request)
    with db() as con:
        return [dict(r) for r in con.execute(
            "SELECT id, name, created, last_seen FROM devices WHERE user=? ORDER BY created DESC", (user,))]


@app.delete("/api/devices/{did}")
def revoke_device(request: Request, did: str):
    user = current_user(request)
    with db() as con:
        if con.execute("DELETE FROM devices WHERE id=? AND user=?", (did, user)).rowcount != 1:
            raise HTTPException(404, "Appareil introuvable")
    return {"ok": True}


@app.get("/api/sync")
def sync(request: Request, since: str = ""):
    """Tout ce qui a changé depuis « since » (ISO 8601). Sans « since » : l'état complet."""
    user = current_user(request)
    if since:
        try:
            dt.datetime.fromisoformat(since)
        except ValueError:
            raise HTTPException(400, "Paramètre since invalide")
    now = now_iso()
    with db() as con:
        q = "SELECT day FROM days WHERE user=?" + (" AND modified > ?" if since else "")
        days = [r["day"] for r in con.execute(q + " ORDER BY day", [user, since] if since else [user])]
        dq = "SELECT day, deleted FROM deleted_clips WHERE user=?" + (" AND deleted > ?" if since else "")
        deleted = [dict(r) for r in con.execute(dq, [user, since] if since else [user])]
    full = [day_summary(user, d) for d in days]
    clips = [{"day": d["day"], "created": d["chosen"]["added"], "duration": d["chosen"]["duration"],
              "size": d["chosen"]["size"], "sha256": d["chosen"]["sha256"], "type": d["chosen"]["type"]}
             for d in full if d["chosen"]]
    s = settings_for(user)
    return {"server_time": now, "api": API_VERSION, "clips": clips, "days": full, "deleted": deleted,
            "settings": {"clip_duration": s["clip_duration"], "reminders": reminders_of(s)},
            "streak": streaks(user)}


# --- appli mobile : réglages, projets et personnalisation du téléphone (sauvegarde / restauration)
MOBILE_STATE_MAX = 2 * 1024 * 1024


@app.get("/api/mobile/state")
def get_mobile_state(request: Request):
    user = current_user(request)
    f = jpath(user, "appli-mobile.json")
    if not f.exists():
        return {}
    try:
        return json.loads(f.read_text())
    except ValueError:
        return {}


@app.put("/api/mobile/state")
async def put_mobile_state(request: Request):
    user = current_user(request)
    raw = await request.body()
    if len(raw) > MOBILE_STATE_MAX:
        raise HTTPException(413, "Trop gros")
    try:
        data = json.loads(raw)
        if not isinstance(data, dict):
            raise ValueError
    except ValueError:
        raise HTTPException(400, "JSON invalide")
    ensure_journal(user)
    f = jpath(user, "appli-mobile.json")
    tmp = f.with_suffix(".partiel")
    tmp.write_text(json.dumps(data, ensure_ascii=False))
    tmp.replace(f)
    return {"ok": True}


# --- polices
@app.get("/api/fonts")
def fonts(request: Request):
    current_user(request)
    return {"default": DEFAULT_FONT, "fonts": list_fonts()}


@app.get("/api/fonts/file")
def font_file(request: Request, id: str):
    current_user(request)
    if not font_ok(id):
        raise HTTPException(404)
    return FileResponse(id, headers={"Cache-Control": "private, max-age=86400"})


MAX_FONT_MB = 20
FONT_MAGIC = {b"\x00\x01\x00\x00": ".ttf", b"true": ".ttf", b"OTTO": ".otf"}


@app.post("/api/fonts")
def add_font(request: Request, file: UploadFile = File(...)):
    """Import d'une police (.ttf / .otf), partagée entre les comptes du serveur."""
    current_user(request)
    if sum(1 for f in list_fonts() if f["custom"]) >= 200:
        raise HTTPException(400, "200 polices importées maximum")
    tmp = save_upload(file, MAX_FONT_MB)
    try:
        with tmp.open("rb") as fh:
            ext = FONT_MAGIC.get(fh.read(4))
        if not ext:
            raise ValueError
        from PIL import ImageFont
        ImageFont.truetype(str(tmp), 24).getbbox("Ag 1 janv.")  # la police doit vraiment se lire
    except Exception:
        tmp.unlink(missing_ok=True)
        raise HTTPException(415, "Ce fichier n'est pas une police lisible (.ttf ou .otf)")
    stem = "".join(c if c.isalnum() or c in " -_" else "-" for c in Path(file.filename or "Police").stem)[:60].strip(" -_") or "Police"
    dest, n = USER_FONTS / f"{stem}{ext}", 2
    while dest.exists():
        dest, n = USER_FONTS / f"{stem}-{n}{ext}", n + 1
    shutil.move(tmp, dest)
    return {"id": str(dest), "name": dest.stem.replace("-", " ").replace("_", " ")}


@app.delete("/api/fonts")
def delete_font(request: Request, id: str):
    require_admin(request)
    p = Path(id).resolve() if font_ok(id) else None
    if not p or not str(p).startswith(str(USER_FONTS.resolve()) + os.sep):
        raise HTTPException(404)
    p.unlink()
    return {"ok": True}


# --- musique
@app.get("/api/music")
def list_music(request: Request):
    user = current_user(request)
    with db() as con:
        return [dict(r) for r in con.execute(
            "SELECT id, name, duration FROM music WHERE user=? ORDER BY created DESC", (user,))]


@app.post("/api/music")
def add_music(request: Request, file: UploadFile = File(...)):
    user = current_user(request)
    with db() as con:
        if con.execute("SELECT COUNT(*) FROM music WHERE user=?", (user,)).fetchone()[0] >= 100:
            raise HTTPException(400, "Bibliothèque pleine (100 morceaux maximum)")
    tmp = save_upload(file, MAX_MUSIC_MB)
    try:
        fmt = sniff(tmp, "audio")
        info = probe(tmp, fmt)
        if not any(s.get("codec_type") == "audio" for s in info.get("streams", [])):
            raise BadMedia("pas de piste audio")
        duration = float(info.get("format", {}).get("duration") or 0)
    except (RuntimeError, BadMedia):
        tmp.unlink(missing_ok=True)
        raise HTTPException(415, "Fichier audio illisible (MP3, M4A, AAC, WAV, FLAC ou OGG)")
    mid = uuid.uuid4().hex[:12]
    folder = jroot(user) / "musiques"
    folder.mkdir(parents=True, exist_ok=True)
    name = f"{mid}{AUDIO_FORMATS[fmt]}"
    shutil.move(tmp, folder / name)
    title = Path(file.filename or "Musique").stem[:80]
    with db() as con:
        con.execute("INSERT INTO music VALUES (?,?,?,?,?,?)",
                    (mid, user, title, name, duration, dt.datetime.now(TZ).isoformat(timespec="seconds")))
    return {"id": mid, "name": title, "duration": duration}


@app.delete("/api/music/{mid}")
def delete_music(request: Request, mid: str):
    user = current_user(request)
    with db() as con:
        row = con.execute("SELECT file FROM music WHERE id=? AND user=?", (mid, user)).fetchone()
        if not row:
            raise HTTPException(404)
        con.execute("DELETE FROM music WHERE id=?", (mid,))
    music_path(user, row["file"]).unlink(missing_ok=True)
    return {"ok": True}


@app.get("/media/music/{mid}")
def music_file(request: Request, mid: str):
    user = current_user(request)
    with db() as con:
        row = con.execute("SELECT file FROM music WHERE id=? AND user=?", (mid, user)).fetchone()
    if not row:
        raise HTTPException(404)
    return FileResponse(music_path(user, row["file"]), media_type="audio/mpeg" if row["file"].endswith(".mp3") else None)


# --- exports
@app.get("/api/films")
def list_films(request: Request):
    user = current_user(request)
    with db() as con:
        rows = con.execute("SELECT * FROM films WHERE user=? ORDER BY created DESC", (user,)).fetchall()
    out = []
    for r in rows:
        d = dict(r)
        d["params"] = json.loads(d["params"] or "{}")
        if d["status"] == "prêt" and not film_path(user, d["id"]).exists():
            d["status"], d["error"] = "erreur", "Fichier introuvable sur le serveur"
        out.append(d)
    return out


@app.post("/api/films")
async def create_film(request: Request):
    user = current_user(request)
    body = await request.json()
    start, end = parse_day(body.get("start")), parse_day(body.get("end"))
    if end < start:
        raise HTTPException(400, "La date de fin est avant la date de début")
    raw = dict(body.get("render", {}))
    s_user = settings_for(user)
    if not body.get("override_format"):  # format du film = celui des réglages, à la date de début
        fmt = format_for(s_user, start.isoformat())
        raw["aspect"], raw["fit"] = fmt["aspect"], fmt["fit"]
    raw["clip_length"] = "origine"
    render = clean_export(raw)
    label = str(body.get("label") or f"{start.isoformat()} → {end.isoformat()}")[:80]
    fid = uuid.uuid4().hex[:12]
    with db() as con:
        pending = con.execute("SELECT COUNT(*) FROM films WHERE user=? AND status IN ('en attente','en cours')",
                              (user,)).fetchone()[0]
        if pending >= MAX_PENDING_EXPORTS:
            raise HTTPException(429, "Déjà 3 exports en cours, attends qu'ils se terminent")
        con.execute("INSERT INTO films (id, user, label, status, params, created) VALUES (?,?,?,?,?,?)",
                    (fid, user, label, "en attente",
                     json.dumps({"start": start.isoformat(), "end": end.isoformat(), "render": render}),
                     dt.datetime.now(TZ).isoformat(timespec="seconds")))
        keep = {k: v for k, v in render.items() if k not in ("aspect", "fit", "clip_length")}
        con.execute("UPDATE settings SET export_prefs=? WHERE user=?", (json.dumps(keep), user))
    export_queue.put(fid)
    return {"id": fid}


@app.delete("/api/films/{fid}")
def delete_film(request: Request, fid: str):
    user = current_user(request)
    with db() as con:
        row = con.execute("SELECT status FROM films WHERE id=? AND user=?", (fid, user)).fetchone()
        if not row:
            raise HTTPException(404)
        if row["status"] in ("en attente", "en cours"):
            raise HTTPException(409, "Export en cours, attends qu'il se termine")
        con.execute("DELETE FROM films WHERE id=?", (fid,))
    film_path(user, fid).unlink(missing_ok=True)
    return {"ok": True}


@app.get("/media/film/{fid}.mp4")
def film_file(request: Request, fid: str, download: int = 0):
    user = current_user(request)
    with db() as con:
        row = con.execute("SELECT label FROM films WHERE id=? AND user=?", (fid, user)).fetchone()
    f = film_path(user, fid)
    if not row or not f.exists():
        raise HTTPException(404)
    safe = "".join(c if c.isalnum() or c in " -_" else "-" for c in row["label"]).strip() or "export"
    return FileResponse(f, filename=f"Une seconde - {safe}.mp4" if download else None, media_type="video/mp4")


# --- réglages
@app.get("/api/settings")
def get_settings(request: Request):
    s = settings_for(current_user(request))
    prefs = dict(DEFAULT_EXPORT)
    prefs.update(json.loads(s["export_prefs"] or "{}"))
    return {"ntfy_url": s["ntfy_url"], "reminders": reminders_of(s), "film_formats": formats_of(s),
            "clip_duration": s["clip_duration"], "keep_originals": bool(s["keep_originals"]), "export": prefs}


@app.put("/api/settings")
async def put_settings(request: Request):
    user = current_user(request)
    body = await request.json()
    settings_for(user)
    url = str(body.get("ntfy_url", "")).strip()
    if len(url) > 300:
        raise HTTPException(400, "Adresse trop longue")
    if url:
        try:
            check_ntfy_url(url)
        except (ValueError, OSError) as e:
            raise HTTPException(400, f"Adresse ntfy refusée : {e}")
    times = body.get("reminders", [])
    if not isinstance(times, list) or len(times) > 8:
        raise HTTPException(400, "8 rappels maximum")
    try:
        times = sorted({dt.time.fromisoformat(str(t)[:5]).strftime("%H:%M") for t in times})
        dur = round(max(0.5, min(10.0, float(body.get("clip_duration", 1)))), 2)
    except (ValueError, TypeError):
        raise HTTPException(400, "Valeur invalide")
    formats = body.get("film_formats")
    if formats is not None:
        if not isinstance(formats, list) or not 1 <= len(formats) <= 20:
            raise HTTPException(400, "Formats invalides")
        clean = {}
        for f in formats:
            if not isinstance(f, dict) or f.get("aspect") not in FILM_ASPECTS or f.get("fit") not in FILM_FITS:
                raise HTTPException(400, "Format invalide")
            clean[parse_day(f.get("from", "2000-01-01")).isoformat()] = {"aspect": f["aspect"], "fit": f["fit"]}
        formats = [{"from": k, **v} for k, v in sorted(clean.items())]
        formats[0]["from"] = "2000-01-01"  # le premier format couvre tout ce qui précède
    with db() as con:
        con.execute("UPDATE settings SET ntfy_url=?, reminders=?, clip_duration=?, keep_originals=? WHERE user=?",
                    (url, json.dumps(times), dur, 1 if body.get("keep_originals") else 0, user))
        if formats is not None:
            con.execute("UPDATE settings SET film_formats=? WHERE user=?", (json.dumps(formats), user))
    return {"ok": True}


@app.post("/api/onboarding")
async def finish_onboarding(request: Request):
    """Guide de premier lancement : durée et format de départ (modifiables ensuite dans les réglages)."""
    user = current_user(request)
    body = await request.json()
    s = settings_for(user)
    with db() as con:
        if not body.get("skip"):
            try:
                dur = float(body.get("clip_duration", 1))
            except (TypeError, ValueError):
                raise HTTPException(400, "Valeur invalide")
            if dur not in (1.0, 1.5, 2.0, 3.0) or body.get("aspect") not in FILM_ASPECTS or body.get("fit") not in FILM_FITS:
                raise HTTPException(400, "Valeur invalide")
            formats = formats_of(s)  # on remplace le format de départ, on garde les changements datés
            formats[0] = {"from": "2000-01-01", "aspect": body["aspect"], "fit": body["fit"]}
            con.execute("UPDATE settings SET clip_duration=?, film_formats=? WHERE user=?",
                        (dur, json.dumps(formats), user))
        con.execute("UPDATE settings SET onboarded=1 WHERE user=?", (user,))
    return {"ok": True}


@app.post("/api/settings/test")
def test_notification(request: Request):
    s = settings_for(current_user(request))
    if not s["ntfy_url"]:
        raise HTTPException(400, "Renseigne d'abord une adresse ntfy")
    try:
        notify(s["ntfy_url"], "Test : les rappels fonctionnent ✅")
    except Exception as e:  # noqa: BLE001
        print(f"[ntfy test] {e}", flush=True)
        raise HTTPException(502, "Échec de l'envoi : vérifie l'adresse ntfy")
    return {"ok": True}


@app.get("/healthz")
def health():
    return {"ok": True}


# ---------------------------------------------------------------- démarrage
migrate_legacy()
with db() as _con:
    _users = [r["username"] for r in _con.execute("SELECT username FROM users")]
for _u in _users:
    ensure_journal(_u)
    reindex_user(_u)


def rescan_loop():
    """Relit régulièrement les dossiers : prend en compte ce qui arrive par Google Drive, Syncthing, une copie…"""
    while True:
        time.sleep(600)
        try:
            with db() as con:
                users = [r["username"] for r in con.execute("SELECT username FROM users")]
            for u in users:
                with _journal_locks[u]:
                    reindex_user(u)
        except Exception as e:  # noqa: BLE001
            print(f"[relecture] {e}", flush=True)


threading.Thread(target=rescan_loop, daemon=True).start()


def housekeeping_loop():
    while True:
        try:
            purge_trash()
            for f in TMP.glob("*"):  # fichiers temporaires oubliés (coupure pendant un envoi)
                if f.is_file() and f.stat().st_mtime < time.time() - 86400:
                    f.unlink(missing_ok=True)
        except Exception as e:  # noqa: BLE001
            print(f"[ménage] {e}", flush=True)
        time.sleep(6 * 3600)


threading.Thread(target=housekeeping_loop, daemon=True).start()

app.mount("/", StaticFiles(directory=STATIC, html=True), name="static")
app = SecurityMiddleware(app)
