<div align="center">

<img src="assets/nabbo-icon.svg" width="128" alt="Nabbo logo">

# Nabbo

**Grab any video. Keep it forever.**

A free video and audio downloader for Android — built in Bangladesh, for everyone.

[![Release](https://img.shields.io/github/v/release/saha-likhon/Nabbo?include_prereleases&label=release)](https://github.com/saha-likhon/Nabbo/releases)
[![Version](https://img.shields.io/badge/version-v0.2.4%20Beta-f5b53f.svg)](https://github.com/saha-likhon/Nabbo/releases/tag/v0.2.4-beta)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-green.svg)](#download)
[![Engine](https://img.shields.io/badge/engine-yt--dlp-red.svg)](https://github.com/yt-dlp/yt-dlp)

[**Download 64-bit APK**](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-arm64-v8a.apk)
· [**Download 32-bit APK**](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-armeabi-v7a.apk)
· [**Website**](https://getnabbo.asf.run/)
· [**Support**](https://getnabbo.asf.run/support)

</div>

> **Beta notice:** Nabbo v0.2.4 Beta is a public beta for Android 8.0 and above. Fetching a link can take a little time, and rough edges are expected. Bug reports are welcome on the [Issues page](https://github.com/saha-likhon/Nabbo/issues).

## Screenshots

Real captures from Nabbo on Android — no mockups.

<div align="center">

<img src="assets/screenshots/home.jpg" width="170" alt="Nabbo home screen — paste a video or audio link">
<img src="assets/screenshots/browser.jpg" width="170" alt="Nabbo in-app browser">
<img src="assets/screenshots/downloads.jpg" width="170" alt="Downloads running with progress">
<img src="assets/screenshots/history.jpg" width="170" alt="Download history with search and filters">
<img src="assets/screenshots/settings.jpg" width="170" alt="Nabbo settings">

</div>

<p align="center">Home · Browser · Downloads · History · Settings</p>

## Features

- **Video downloads** — save video in the quality you choose, up to 2160p where the source offers it, with audio and video merged automatically
- **Audio downloads** — extract audio as MP3 and other formats, with quality options
- **Configure before you download** — choose download type, format selection, quality, subtitles, thumbnail and metadata up front, then pick the exact format
- **Playlists** — queue a whole playlist instead of pasting links one at a time
- **Subtitles & thumbnails** — download, embed and keep cover art and metadata with your files
- **Download queue** — pause, resume and cancel, with progress notifications and a searchable history
- **Custom commands** — run your own yt-dlp command templates and shortcuts for full control
- **SponsorBlock & cookies** — skip sponsor segments where data is available, and use cookies for sites that need a signed-in session
- **Network controls** — mobile-data toggle, speed limit, proxy, concurrent fragments and retries
- **In-app browser** — browse YouTube, Facebook, TikTok and Instagram inside Nabbo; the Download button lights up on the video you are watching, including TikTok/Instagram/Facebook feeds
- **Floating download button** — a small Nabbo bubble over other apps: copy a link, tap the bubble, download
- **In-app player** — play downloaded video and audio inside Nabbo, no "Open with" another player
- **Private vault** — hide downloads in app-private storage behind a PIN, invisible to the gallery and other apps
- **Fingerprint / PIN app lock** — optional lock for the whole app
- **Duplicate warning** — Nabbo warns you before downloading the same file again
- **Share-sheet support** — "Download with Nabbo" in any app's Share menu, plus home-screen shortcuts
- **Update notice** — the app tells you when a new version is available
- **English & বাংলা** interface, light/dark themes and dynamic colour
- **Small and free** — about 33 MB, no ads, no account, no subscription

## Download

| File | For | Size |
| --- | --- | --- |
| [Nabbo-0.2.4-beta-arm64-v8a.apk](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-arm64-v8a.apk) | 64-bit phones (most modern phones) | 33.4 MB |
| [Nabbo-0.2.4-beta-armeabi-v7a.apk](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-armeabi-v7a.apk) | 32-bit / older phones | 31.9 MB |

Both need **Android 8.0 or above**. If one says "App not installed", try the other. SHA-256 checksums are in [SHA256SUMS.txt](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/SHA256SUMS.txt) on the [release page](https://github.com/saha-likhon/Nabbo/releases/tag/v0.2.4-beta). Nabbo is not on the Google Play Store — GitHub Releases and the [official website](https://getnabbo.asf.run/) are the only official download sources.


## Telegram bot — no install needed

Prefer not to install anything? [**Nabbo Bot**](https://t.me/nabdownloader_bot) on Telegram does the same job in chat: send a link, choose video quality or MP3/M4A audio, and the file arrives right there. It also works in a browser through [Telegram Web](https://web.telegram.org/k/#@nabdownloader_bot) (free Telegram account, one-time login). Files up to 50 MB in chat — for bigger files and full options, use the Nabbo app.

## How to use

1. Copy a video or audio link, or share it to Nabbo from another app.
2. Tap **Download** and set up the download: video, audio or command; quality; subtitles and thumbnail.
3. Pick the exact format — suggested merge, audio-only, or video with or without audio, with resolution and file size shown.
4. Tap download. Files save to `Download/Nabbo` by default; change the folder any time in Settings.

On first launch Nabbo asks only for the permissions downloading needs (notifications, and storage on Android 8/9). You can say no — the app still opens, and you can allow later in Settings.

## Supported sites & honest limits

Nabbo is powered by [yt-dlp](https://github.com/yt-dlp/yt-dlp), so it works with the thousands of sites yt-dlp supports. That said, honestly:

- Some sites change often; a link that worked yesterday may need an engine update. Nabbo updates its engine in the background.
- Private, paid, DRM-protected or login-walled content may not download, even with cookies.
- Fetching formats can take a few seconds, especially on slow networks.
- This is a beta: expect rough edges, and please [report problems](https://github.com/saha-likhon/Nabbo/issues) with the link and what happened.

## FAQ

**Which APK should I download?**
64-bit for most phones from the last several years; 32-bit for older phones. Both are the same app.

**Why is Nabbo not on the Google Play Store?**
Downloader apps are restricted by Play Store policy, so Nabbo is distributed directly through GitHub Releases and its website.

**Where do my downloads go?**
`Download/Nabbo` by default. Pick a custom folder in Settings → Directory.

**Does Nabbo need an account?**
No. No account, no ads, no subscription.

**A download failed. What can I do?**
Check the link in a browser, try again on a stable connection, and make sure the engine is up to date (Settings → About). If it still fails, open an issue with the link.

**Is downloading legal?**
That depends on the content and your local law. Only download content you have the right to save, and respect creators and copyright.

## Support

Nabbo is free. If it helps you, you can support development via **Send Money** with bKash or any bank app (Bangla QR) on the [support page](https://getnabbo.asf.run/support) — in English and বাংলা. Support is voluntary and goes directly toward development. Thank you for supporting Nabbo.

## Source code

Nabbo is **open source** under the [GPL-3.0 licence](LICENSE). The full Android
app source lives in this repository — start with
[`app/src/main/java/com/sahalikhon/yoink/`](app/src/main/java/com/sahalikhon/yoink/)
(the package name predates the Nabbo rename and stays for update compatibility).

Build it yourself with JDK 17 and the Android SDK (compileSdk 35):

```bash
./gradlew :app:assembleRelease
```

Release signing is optional: without a keystore the build still configures and
debug builds work. The native yt-dlp/FFmpeg/Python bundles come from
[youtubedl-android](https://github.com/yausername/youtubedl-android) on Maven
Central; the pruned ARM overrides in `app/src/main/jniLibs/` are documented in
[that folder's README](app/src/main/jniLibs/README.md).

## Credits

Nabbo stands on open-source work:

- [yt-dlp](https://github.com/yt-dlp/yt-dlp) — extracts and downloads media (The Unlicense)
- [youtubedl-android](https://github.com/yausername/youtubedl-android) — runs yt-dlp on Android (GPL-3.0)
- [FFmpeg](https://ffmpeg.org/) — merging, converting and embedding (LGPL/GPL)

## Disclaimer

Nabbo is a tool for downloading media you have the right to access. The developer is not responsible for how the app is used. Respect copyright, creators, and the terms of the sites you use.

---

<div align="center">

Made in Bangladesh · বাংলাদেশে তৈরি — by [Rakesh Saha Likhon](https://github.com/saha-likhon)

[Website](https://getnabbo.asf.run/) · [Releases](https://github.com/saha-likhon/Nabbo/releases) · [Issues](https://github.com/saha-likhon/Nabbo/issues) · [Support](https://getnabbo.asf.run/support)

</div>
