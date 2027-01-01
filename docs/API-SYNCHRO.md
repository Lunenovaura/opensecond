# API de synchronisation (pour l'appli mobile)

L'appli mobile fonctionne **hors ligne d'abord** : elle filme et stocke les secondes sur le téléphone, puis se synchronise dès que le serveur est joignable (en général sur le Wi-Fi de la maison). Le serveur n'a jamais besoin d'être exposé sur Internet.

Version de l'API : `1`. Toutes les réponses sont en JSON.

## 1. Appairage par QR code

Dans l'appli web : **Réglages > Téléphones connectés > Connecter un téléphone**. Le QR code contient :

```json
{"app":"une-seconde","server":"http://192.168.1.20:8095","code":"…"}
```

Le code est valable 10 minutes et ne sert qu'une fois. L'appli l'échange contre un jeton d'appareil :

```
POST /api/devices/claim
{"code": "…", "name": "Pixel de Camille"}
→ {"token": "…", "device_id": "…", "user": "camille", "api": 1}
```

Stocke le jeton dans le stockage sécurisé du téléphone (Android Keystore). Envoie-le ensuite à chaque requête :

```
Authorization: Bearer <token>
```

Le jeton ne sert qu'à ce compte. Il ne donne pas accès à l'administration, même pour un compte administrateur côté web. L'utilisateur peut le révoquer depuis l'appli web, et il est aussi révoqué si le compte est désactivé ou supprimé.

## 2. Savoir si on est « à la maison »

```
GET /api/ping        (sans authentification)
→ {"app": "une-seconde", "api": 1}
```

Si la réponse arrive, le serveur est joignable : lance la synchronisation.

## 3. Récupérer l'état du serveur

```
GET /api/sync                     → état complet
GET /api/sync?since=<server_time> → seulement ce qui a changé
→ {
  "server_time": "2026-12-31T19:17:12+01:00",
  "clips":   [{"day":"2026-12-30","created":"…","duration":1.0,"size":958811,"sha256":"…","client_id":"abc-123"}],
  "deleted": [{"day":"2026-12-29","deleted":"…"}],
  "settings": {"clip_duration":1.5,"reminder_time":"21:00"},
  "streak":  {"streak":12,"best_streak":30,"today_done":true,"total":120,"first_day":"2026-01-01"}
}
```

Conserve `server_time` et renvoie-le en `since` à la synchronisation suivante. Prévois une marge d'une minute : les doublons se repèrent avec `sha256`.

## 4. Envoyer une seconde filmée hors ligne

```
POST /api/clips   (multipart/form-data)
file        la vidéo (MP4/MOV/MKV/WebM…, 1 Go max)
day         AAAA-MM-JJ
start       début de la séquence en secondes (0 si la vidéo est déjà coupée)
duration    0.5 à 10 (1, 1.5, 2 ou 3 dans l'interface)
rotation    0, 90, 180 ou 270
keep_audio  true / false
client_id   identifiant unique généré par l'appli (UUID) — rend l'envoi idempotent
if_absent   true pour ne pas écraser une seconde déjà présente ce jour-là
→ {"day":"…","sha256":"…","size":…, "streak":…, "milestone":…}
```

- **Renvoi après une coupure** : même `client_id` pour le même jour. Le serveur répond `"duplicate": true` sans rien refaire.
- **Conflit** (une seconde a déjà été ajoutée ce jour-là depuis un autre appareil) : avec `if_absent=true`, le serveur répond `409`. L'appli demande alors à l'utilisateur laquelle garder.

## 4 bis. Réserve, choix et légende

```
GET    /api/days/<AAAA-MM-JJ>                 fiche complète du jour (seconde choisie + réserve + légende)
PUT    /api/days/<AAAA-MM-JJ>                 {"caption": "…"}
POST   /api/items/<AAAA-MM-JJ_n>/choose       l'élément n devient la seconde du jour
PUT    /api/items/<AAAA-MM-JJ_n>              {"forward": true, "sound": true, "duration": 2}
POST   /api/items/<AAAA-MM-JJ_n>/move         {"day": "AAAA-MM-JJ"}  déplace vers un autre jour
DELETE /api/items/<AAAA-MM-JJ_n>              envoie l'élément à la corbeille
```

L'envoi (`POST /api/clips`) accepte aussi des **photos** (JPEG, PNG, WebP) et ces champs :
`placement` (`auto`, `choisi` ou `reserve`), `caption` (légende du jour), `forward` (son mis en avant).

`GET /api/sync` renvoie en plus `days` : la fiche complète de chaque jour modifié.

## 5. Garder une copie locale (option « tout garder sur le téléphone »)

```
GET /media/clip/<AAAA-MM-JJ>.mp4     la seconde choisie (vidéo) — vérifie son sha256
GET /media/clip/<AAAA-MM-JJ>.photo   la seconde choisie (photo)
GET /media/clip/<AAAA-MM-JJ>.jpg     sa miniature
GET /media/item/<AAAA-MM-JJ_n>       n'importe quel élément (réserve comprise), ?thumb=1 pour la miniature
```

## 6. Supprimer

```
DELETE /api/clips/<AAAA-MM-JJ>
```

La suppression apparaît dans `deleted` pour les autres appareils.

## Erreurs

| Code | Sens |
| --- | --- |
| 401 | jeton invalide ou révoqué : refaire l'appairage |
| 409 | conflit (voir plus haut) |
| 413 | fichier trop gros |
| 415 | format de vidéo non pris en charge |
| 429 | trop de tentatives : attendre 15 minutes |
