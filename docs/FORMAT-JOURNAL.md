# Format du journal « Une seconde » — version 1

Ce document décrit **comment les vidéos et leurs informations sont rangées**. C'est la base commune de l'appli Android, du serveur Docker et de toutes les synchronisations (Google Drive, NAS, Syncthing…).

Principes :

- **Lisible sans l'appli** : des dossiers par année, des fichiers nommés par date, des vidéos MP4 standard. Si l'appli disparaît, les souvenirs restent utilisables.
- **Synchroniser = copier des fichiers** : aucune base de données à partager. Chaque jour a son propre petit fichier, donc deux appareils modifient rarement le même fichier.
- **Tout ce qui se recalcule ne se synchronise pas** (miniatures, cache, exports).

## Arborescence

```
Une seconde/
├── journal.json                  informations générales du journal
├── 2027/
│   ├── 2027-01-14.json           informations du jour (voir plus bas)
│   ├── 2027-01-14.mp4            la seconde choisie, déjà coupée et prête au montage
│   ├── 2027-02-03.json
│   ├── 2027-02-03.jpg            un jour « photo » : la photo choisie
│   └── reserve/
│       ├── 2027-01-14_2.mp4      autres vidéos/photos gardées pour ce jour
│       └── 2027-01-14_3.jpg
├── originaux/                    facultatif : vidéos complètes, pour les sauvegardes
│   └── 2027/
│       └── 2027-01-14_1.mp4
├── musiques/                     musiques importées pour les montages
├── corbeille/                    éléments supprimés, gardés 30 jours avant effacement
│   └── 2027/…
├── exports/                      films montés (non synchronisés par défaut)
└── .cache/                       miniatures, aperçus (jamais synchronisé)
```

Règles de nommage :

- les dates sont en **heure locale de l'appareil** au format `AAAA-MM-JJ` ;
- les noms de fichiers ne contiennent que des chiffres, des lettres sans accent, `-`, `_` et `.` ;
- un jour a **au plus une** seconde choisie (`AAAA-MM-JJ.mp4` ou `AAAA-MM-JJ.jpg`) ;
- les éléments en réserve sont numérotés `_2`, `_3`… Le numéro ne change jamais, même si on en supprime un.

## `journal.json`

```json
{
  "format": "une-seconde",
  "version": 1,
  "titre": "Mon année",
  "cree": "2027-01-01T09:12:00+01:00",
  "reglages": {
    "duree_par_defaut": 1.0
  }
}
```

## Fichier d'un jour : `AAAA-MM-JJ.json`

La seconde choisie et les éléments en réserve ont **exactement la même forme** : passer un élément de la réserve à « choisi » revient à déplacer son fichier et son bloc.

```json
{
  "jour": "2027-01-14",
  "choisi": {
    "numero": 1,
    "fichier": "2027/2027-01-14.mp4",
    "type": "video",
    "duree": 1.5,
    "son": true,
    "son_en_avant": false,
    "sha256": "9f2c…",
    "taille": 958811,
    "ajoute": "2027-01-14T21:05:11+01:00",
    "date_tournage": "2027-01-12T14:03:22+01:00",
    "original": "originaux/2027/2027-01-14_1.mp4",
    "debut": 2.35,
    "rotation": 0,
    "client_id": "7d0c6f0e-…"
  },
  "legende": "Premier bain de mer de Shiba",
  "reserve": [
    { "numero": 2, "fichier": "2027/reserve/2027-01-14_2.mp4", "type": "video", "duree": 1.0, "son": true, "…": "…" },
    { "numero": 3, "fichier": "2027/reserve/2027-01-14_3.jpg", "type": "photo", "duree": 2.0, "…": "…" }
  ],
  "modifie": "2027-01-14T21:05:11+01:00",
  "appareil": "pixel-anthony"
}
```

| Champ | Sens |
| --- | --- |
| `numero` | numéro de l'élément dans le jour. Il ne change jamais (c'est lui qui donne les noms `_2`, `_3`…) |
| `fichier` | chemin du fichier, relatif au dossier du journal |
| `type` | `video` ou `photo` |
| `duree` | durée dans le film (0,5 à 10 s). Pour une photo, durée d'affichage avec zoom animé |
| `son` | garder le son de la vidéo |
| `son_en_avant` | pendant cette séquence, la musique du montage baisse et le son de la vidéo passe devant |
| `sha256`, `taille` | empreinte et taille du fichier, pour vérifier les copies |
| `ajoute` | date d'ajout au journal |
| `date_tournage` | date lue dans le fichier, **à titre d'information**. Le jour du journal est celui choisi par l'utilisateur, même s'il est différent |
| `original` | fichier complet d'origine, s'il est conservé |
| `debut`, `rotation` | comment la séquence a été découpée dans l'original (pour la refaire autrement plus tard) |
| `client_id` | identifiant unique donné par l'appareil qui a envoyé l'élément (évite les doublons) |
| `legende` | texte libre du jour, affichable dans le film avec ou à la place de la date |
| `modifie`, `appareil` | dernière modification et appareil qui l'a faite (servent à régler les conflits) |

Les lecteurs **ignorent les champs qu'ils ne connaissent pas**. Une future version peut donc ajouter des informations sans casser les anciennes applis.

## Caractéristiques des fichiers

Pour que n'importe quel appareil puisse monter le film sans tout réencoder :

- **Seconde choisie (vidéo)** : MP4, vidéo H.264 (profil High), 30 images/s, plus grand côté 1920 px maximum, orientation déjà appliquée ; son AAC stéréo 48 kHz (piste silencieuse si pas de son).
- **Seconde choisie (photo)** : JPEG, plus grand côté 2560 px maximum, orientation déjà appliquée.
- **Localisation** : les coordonnées GPS sont retirées des secondes choisies. Elles ne restent que dans les originaux, qui ne quittent jamais les espaces privés de l'utilisateur.
- **Originaux et réserve** : fichiers tels quels (MP4, MOV, JPEG, HEIC…).

## Synchronisation

- **Un élément n'est jamais supprimé d'un côté sans passer par `corbeille/`.** Un téléphone perdu ou une erreur ne peut donc pas effacer les sauvegardes.
- **Conflit** (le même jour modifié sur deux appareils avant synchronisation) : la version dont le champ `modifie` est le plus récent gagne. L'autre est gardée dans la réserve du jour, pour que rien ne soit perdu.
- **Vérification** : après chaque copie, l'empreinte `sha256` est contrôlée.
- **Ce qui ne se synchronise pas** : `.cache/`, et `exports/` par défaut.

## Sur le serveur Docker

Le serveur range les fichiers de chaque utilisateur selon ce même format, dans `/media/<utilisateur>/Une seconde/`. Un utilisateur peut donc copier son dossier du serveur vers Google Drive (ou l'inverse) sans conversion.

Les fichiers sont la référence : le serveur relit les dossiers toutes les 10 minutes (ou à la demande, depuis l'administration), donc un jour copié à la main ou arrivé par une synchronisation externe apparaît tout seul dans l'appli.

### Cadrage et adaptation d'une seconde (facultatifs)

- `adaptation` : `"flou"`, `"bandes"` ou `"recadrer"`. Remplace, pour cette seconde seulement, l'adaptation du film (« Mon film »). Absent = réglage du film.
- `cadrage` : `{"x": 0.5, "y": 0.5, "zoom": 1}`. Cadrage choisi à la main : l'image remplit le cadre (comme `recadrer`), agrandie de `zoom` (1 à 4), et `x` / `y` disent où se place la fenêtre dans ce qui dépasse (0 = bord gauche ou haut, 0,5 = centré, 1 = bord droit ou bas). Absent = cadrage automatique.

Ces deux champs ne modifient jamais le fichier : ils ne servent qu'au montage.
