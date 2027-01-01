#!/bin/sh
# Prépare les dossiers puis lance l'appli SANS les droits root.
set -e
APP_UID="${PUID:-1000}"
APP_GID="${PGID:-1000}"

# /data (disque local) : on peut en prendre possession entièrement
mkdir -p "${DATA_DIR:-/data}"
chown -R "$APP_UID:$APP_GID" "${DATA_DIR:-/data}"
chmod 700 "${DATA_DIR:-/data}"

# /media et /backups peuvent être des partages NAS : on ne touche qu'au dossier racine
for d in "${MEDIA_DIR:-}" "${BACKUP_DIR:-}"; do
  [ -z "$d" ] && continue
  mkdir -p "$d" 2>/dev/null || true
  chown "$APP_UID:$APP_GID" "$d" 2>/dev/null || true
  if ! setpriv --reuid="$APP_UID" --regid="$APP_GID" --clear-groups sh -c "touch '$d/.test-ecriture' && rm -f '$d/.test-ecriture'" 2>/dev/null; then
    echo "ERREUR : l'utilisateur $APP_UID:$APP_GID ne peut pas écrire dans $d."
    echo "  -> Sur un partage NAS, monte-le avec les bons droits (uid=$APP_UID,gid=$APP_GID)"
    echo "     ou règle PUID / PGID dans le compose sur le propriétaire des fichiers du partage."
    exit 1
  fi
done

exec setpriv --reuid="$APP_UID" --regid="$APP_GID" --clear-groups --no-new-privs \
  uvicorn main:app --host 0.0.0.0 --port 8080 \
  --proxy-headers --forwarded-allow-ips "${TRUSTED_PROXIES:-127.0.0.1}" \
  --no-server-header --limit-concurrency 64 --timeout-keep-alive 10
