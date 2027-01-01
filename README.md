<p align="center">
  <img src="docs/identite/banniere-github-1280x640.png" alt="OpenSecond — One second a day. Yours forever." width="720">
</p>

<p align="center">
  <b>English</b> · <a href="README.fr.md">Français</a>
</p>

# OpenSecond

**Film one second of your day, every day — and watch your year as a film.**

OpenSecond is a free and open-source Android app for the "one second a day" video diary. Pick a second from a video (or a photo), day after day, and OpenSecond turns them into a movie of your year, your summer, your trip or your baby's first months.

No account, no ads, no tracking, no Google services required. Your memories stay **on your phone**, in an open format you can read without the app — and you choose where they are backed up.

💛 Enjoying it? [Support the project on Ko-fi](https://ko-fi.com/opensecond)

## Features

- 📅 **Calendar** of your seconds, with thumbnails, your 🔥 streak and your record
- 🎥 **Film right away** or **pick from your gallery**, for today or for any past day
- ✂️ **Choose the exact second** with a slider, add a caption
- 🖼️ **Photos welcome** too (shown with a gentle zoom in the film)
- 🔒 **Private by design**: everything stays on the phone, GPS data removed from your seconds
- 🎨 Light and dark theme, themed (monochrome) icon on Android 13+
- 📂 **Open format**: one folder per year, one file per day — [the format is documented](docs/FORMAT-JOURNAL.md)

### Coming next

- Video **projects** on any period: a full year (default), a summer, a trip, a birth…
- **Film export** on the phone: 16:9, 9:16, 1:1, 4:5, music, date and caption overlay
- **Backups** of your choice, on Wi-Fi only:
  - on your **Google Drive** (works without Google Play services),
  - on your **own server** (the optional OpenSecond server, or any WebDAV NAS),
  - or in a phone folder synced by another app (Syncthing, FolderSync…)
- Widgets, reminders, English and other languages in the app
- Release on **F-Droid**

## Download

OpenSecond is in early testing (version 0.1).

- **Test APK**: open the [Actions tab](../../actions/workflows/android.yml), pick the latest successful run, and download **OpenSecond-test-apk**. Unzip it and install the `.apk` on your phone (Android 10 or later). New test builds install over the previous one.
- F-Droid and GitHub Releases: coming with version 1.0.

## Optional: your own server 🖥️

For those who want it, OpenSecond also comes with a small **Docker server**: a home backup space for several people (invite-only accounts) and a **web app** to edit and export your films from a computer. It is designed to stay on your home network, never exposed to the Internet.

→ [Server documentation](server/README.md)

## Project

| Folder | Content |
| --- | --- |
| [`android/`](android/) | The Android app (Kotlin, Jetpack Compose, Media3) |
| [`server/`](server/) | The optional Docker server and web app (Python, FastAPI, FFmpeg) |
| [`docs/`](docs/) | Open file format, sync API, specifications, brand guidelines |

The app is built automatically by GitHub Actions on every change — no Android Studio needed.

## License

[AGPL-3.0-or-later](LICENSE). The name, logo and brand guidelines are in [`docs/identite/`](docs/identite/).
