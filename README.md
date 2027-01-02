<p align="center">
  <img src="docs/identite/banniere-github-1280x640.png" alt="OpenSecond — One second a day. Yours forever." width="720">
</p>

<p align="center">
  <b>English</b> · <a href="README.fr.md">Français</a>
</p>

# OpenSecond

**Film one second of your day, every day — and watch your year as a film.**

OpenSecond is a free and open-source Android app for the "one second a day" video diary. Keep one second a day — a video or a photo — and OpenSecond turns them into a film of your year, your summer, your trip or your baby's first year.

No account, no ads, no tracking, no Google services required. Your memories stay **on your phone**, in an open format you can read without the app, and you choose where they are backed up.

<p align="center">
  <a href="https://github.com/Lunenovaura/opensecond/releases/latest/download/OpenSecond.apk"><img src="docs/boutons/download-en.svg" alt="Download OpenSecond for Android" width="460"></a>
</p>

<p align="center">
  Open this page **on your Android phone** and tap the button.<br>
  <a href="https://lunenovaura.github.io/opensecond/">Visit the website</a> · <a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/Lunenovaura/opensecond">Automatic updates with Obtainium</a>
</p>

💛 Enjoying it? [Support the project on Ko-fi](https://ko-fi.com/opensecond)

## Features

**Capture**
- 🎥 **Built-in camera** framed to your film format, or pick a video or photo from your gallery (the gallery shows what you shot that day, videos and photos)
- ✂️ **Film-strip editor**: choose the exact moment, frame it with your finger (drag and pinch), rotate, keep the full frame on a black or **blurred background**
- 🖼️ **Photos** with a gentle slow zoom or pan
- 🔊 **Highlight the sound** of a second (a laugh, a joke…): the music dips underneath
- Sequence length of 1, 1.5, 2, 3 seconds… or custom, up to 10 s

**Projects**
- 🎯 **Video projects on any period**: a year (default), a month, a summer, a birth, your own dates
- 🎨 Each project has **its own colour** and film settings; swipe between projects on the calendar
- 🔥 **Streaks**, records, and the 12-segment ring that fills up as your project goes on
- 🏁 Finished projects stay in your history, with a mosaic of their seconds; OpenSecond offers to start the next one (next month, quarter or year)

**Film**
- 🎬 **Export on the phone** in 16:9, 9:16, 1:1 or 4:5, up to 1080p
- Date and/or caption on the images, with your own imported fonts
- 🎵 Your music, with fade in/out, volume controls and a "music only" mode

**Everyday**
- 🗓️ **Your calendar, your way**: the classic 7-column calendar, or large thumbnails from 6 down to 1 column to really see your seconds
- 🔔 Notifications: **surprise** times, end-of-day "your flame is about to go out", fixed times — only on days your second is missing
- 🧩 **Home-screen widget**: your flame and project ring, a ＋ button to film, and today's second once it's done
- Optional app icon that fills up with your project
- 🌍 6 languages: English, French, Spanish, Portuguese, German, Italian
- Light and dark theme, themed icon on Android 13+

**Backups and privacy**
- 💾 Back up to **Google Drive** (works without Google Play services, OpenSecond only sees its own folder), your **own OpenSecond server** (Docker) or any **WebDAV NAS** (Synology, QNAP, Nextcloud…)
- Per project: **seconds only** (very light) or **full videos** too; choose what happens to finished projects
- ♻️ **Full restore** on a new phone: seconds, captions, framing, projects, settings and fonts
- 🔒 Everything stays on the phone by default; the app only talks to the addresses you set up
- 📂 **Open format**: one folder per year, one file per day — [documented here](docs/FORMAT-JOURNAL.md)

## Download

OpenSecond is available for Android 10 and later.

**Install in 3 steps, no GitHub knowledge needed:**
1. On your phone, tap [**Download OpenSecond.apk**](https://github.com/Lunenovaura/opensecond/releases/latest/download/OpenSecond.apk) (about 7 MB).
2. Open the downloaded file. If Android asks, allow your browser to install apps ("unknown sources").
3. Tap **Install**. To update, do the same again: the new version installs over the old one without losing anything.
- **Automatic updates with [Obtainium](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/Lunenovaura/opensecond)**: tap the link on your phone (with Obtainium installed), or add `https://github.com/Lunenovaura/opensecond` in Obtainium. New public versions then arrive on their own.
- Google Play and F-Droid: planned for later.

## Optional: your own backup server 🖥️

For those who want it, OpenSecond comes with a small **Docker server**: a home backup space for the whole family. Connect a phone by scanning a QR code; a light web app lets you check your calendar and projects from a computer. It is designed to stay on your home network, never exposed to the Internet.

→ [Server documentation](server/README.md)

## Project

| Folder | Content |
| --- | --- |
| [`android/`](android/) | The Android app (Kotlin, Jetpack Compose, Media3, CameraX) |
| [`server/`](server/) | The optional Docker backup server and its web app (Python, FastAPI) |
| [`docs/`](docs/) | Open file format, sync API, specifications, brand guidelines |

The app is built automatically by GitHub Actions on every change — no Android Studio needed.

## License

[AGPL-3.0-or-later](LICENSE). The name, logo and brand guidelines are in [`docs/identite/`](docs/identite/).
