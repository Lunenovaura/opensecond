Title: [AppRequest] OpenSecond

**App**: OpenSecond — one second a day, and at the end the film of your year.
**Source code**: https://github.com/Lunenovaura/opensecond
**Releases (signed APK)**: https://github.com/Lunenovaura/opensecond/releases (asset `OpenSecond.apk`, about 7 MB)
**Package name**: app.opensecond
**License**: AGPL-3.0-or-later
**Fastlane metadata**: `fastlane/metadata/android/` (en-US, fr-FR), with icon, feature graphic and 7 screenshots

**Description**
OpenSecond records one second of video per day and turns them into a film (per year, month or project). Built-in camera framed to the film's format, captions, cropping, animated photos, several projects, export up to 4K with music, streak and reminders, home screen widget. No account, no ads, no trackers, works without Google services. Optional backup to Google Drive (browser sign-in, drive.file scope only), a WebDAV NAS or a self-hosted OpenSecond server (Docker).

**Permissions**
- CAMERA, RECORD_AUDIO: built-in camera
- READ_MEDIA_VIDEO / READ_MEDIA_IMAGES: pick the day's video or photo from the gallery
- INTERNET, ACCESS_NETWORK_STATE: optional backup (Wi-Fi only option)
- POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED: daily reminder (rescheduled after a reboot)
- READ/WRITE_EXTERNAL_STORAGE (Android 10–12 only): the journal lives in Documents/OpenSecond

**Checklist**
- [x] I am the developer of the app.
- [x] The app complies with the App Inclusion Policy (APK < 30 MB, no proprietary libraries, no trackers, no self-updater).
- [x] The app is not already listed in the repo or issue tracker.
- [x] The Fastlane folder is available in the app's repo.

**About AI**
I'm a graphic designer, not a developer: the code was written with the help of an AI assistant (Claude), following my specifications. I test every version myself on my own phone (GrapheneOS) before it is published, and the test builds are kept separate from the public releases.

**Further notices**
Releases are published from the `public` branch by GitHub Actions and signed with the project's key (SHA-256 certificate fingerprint available on request).
