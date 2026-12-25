<div align="center">

<img src="assets/nabbo-icon.svg" width="128" alt="Nabbo logo">

# Nabbo

### Video & Audio Downloader for Android

**Grab any video. Keep it forever.**

A free, open-source video and audio downloader for Android — paste a link,
pick your quality, download. No ads, no account, no subscription.
Built in Bangladesh, for everyone.

[![Release](https://img.shields.io/github/v/release/saha-likhon/Nabbo?include_prereleases&label=release)](https://github.com/saha-likhon/Nabbo/releases)
[![Version](https://img.shields.io/badge/version-v0.2.4%20Beta-f5b53f.svg)](https://github.com/saha-likhon/Nabbo/releases/tag/v0.2.4-beta)
[![Downloads](https://img.shields.io/github/downloads/saha-likhon/Nabbo/total?label=downloads)](https://github.com/saha-likhon/Nabbo/releases)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-green.svg)](#download)
[![Licence](https://img.shields.io/github/license/saha-likhon/Nabbo?label=licence)](LICENSE)
[![Engine](https://img.shields.io/badge/engine-yt--dlp-red.svg)](https://github.com/yt-dlp/yt-dlp)
[![Get it on Obtainium](https://img.shields.io/badge/Get%20it%20on-Obtainium-2ea44f.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.sahalikhon.yoink%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fsaha-likhon%2FNabbo%22%2C%22author%22%3A%22saha-likhon%22%2C%22name%22%3A%22Nabbo%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D)

<p align="center">
  <a href="https://store.appforshare.io/apps/com.sahalikhon.yoink"><img src="https://img.shields.io/badge/Also%20on-AppForShare-E65100?style=for-the-badge" alt="Also on AppForShare"></a>
  <a href="https://www.opensourceplaystore.com/app/nabbo/"><img src="https://img.shields.io/badge/Also%20on-Open%20Source%20Play%20Store-2E7D32?style=for-the-badge" alt="Also on Open Source Play Store"></a>
  <a href="https://uptozishu.zishuai.cloud/apps/com.sahalikhon.yoink/"><img src="https://img.shields.io/badge/Also%20on-UptoZishu-1565C0?style=for-the-badge" alt="Also on UptoZishu"></a>
  <a href="https://appteka.store/app/6c1r353022"><img src="https://img.shields.io/badge/Also%20on-Appteka-6A1B9A?style=for-the-badge" alt="Also on Appteka"></a>
  <a href="https://sourceforge.net/projects/nabbo/"><img src="https://img.shields.io/badge/Also%20on-SourceForge-FF6600?style=for-the-badge" alt="Also on SourceForge"></a>
  <a href="https://github.com/pcqpcq/open-source-android-apps"><img src="https://img.shields.io/badge/Also%20on-pcqpcq%20list-0A0A0C?style=for-the-badge" alt="Also on pcqpcq list"></a>
  <a href="https://github.com/MoonWalker440/Music-Megathread"><img src="https://img.shields.io/badge/Also%20on-Music-Megathread-37474F?style=for-the-badge" alt="Also on Music-Megathread"></a>
</p>

[**Download 64-bit APK**](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-arm64-v8a.apk)
· [**Download 32-bit APK**](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-armeabi-v7a.apk)
· [**Website**](https://getnabbo.asf.run/)
· [**Telegram Bot**](https://t.me/nabdownloader_bot)
· [**Support**](https://getnabbo.asf.run/support)
· [**Get it on Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.sahalikhon.yoink%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fsaha-likhon%2FNabbo%22%2C%22author%22%3A%22saha-likhon%22%2C%22name%22%3A%22Nabbo%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D)

</div>

> **Beta notice:** Nabbo v0.2.4 Beta is a public beta for Android 8.0 and
> above. Fetching a link can take a little time, and rough edges are
> expected. Bug reports are welcome on the
> [Issues page](https://github.com/saha-likhon/Nabbo/issues).

## Contents

- [Screenshots](#screenshots)
- [Features](#features)
- [Download](#download)
- [No install? Bot & website](#no-install-bot--website)
- [How to use](#how-to-use)
- [Supported sites & honest limits](#supported-sites--honest-limits)
- [FAQ](#faq)
- [Privacy](#privacy)
- [Building from source](#building-from-source)
- [Contributing](#contributing)
- [Support](#support)
- [Credits](#credits)
- [Licence](#licence)

## Screenshots

Real captures from Nabbo on Android — no mockups.

<div align="center">

<img src="assets/screenshots/home.jpg" width="170" alt="Nabbo home screen — paste a video or audio link">
<img src="assets/screenshots/browser.jpg" width="170" alt="Nabbo in-app browser">
<img src="assets/screenshots/downloads.jpg" width="170" alt="Downloads running with progress">
<img src="assets/screenshots/history.jpg" width="170" alt="Download history with search and filters">
<img src="assets/screenshots/settings.jpg" width="170" alt="Nabbo settings">

Home · Browser · Downloads · History · Settings

</div>

## Features

### Downloading

- **Video up to 2160p** — save video in the quality you choose, where the
  source offers it, with audio and video merged automatically
- **Audio extraction** — MP3, M4A and other formats, with quality options
- **1,000+ websites** — powered by [yt-dlp](https://github.com/yt-dlp/yt-dlp),
  so Facebook, Instagram, TikTok, YouTube and many more just work
- **Original-language audio** — a Bengali video downloads with Bengali audio,
  not a translated dub
- **Phone-friendly files** — H.264 video + AAC audio preferred at the same
  quality, so downloads actually play on your phone instead of showing a
  black screen
- **Playlist download-all** — queue a whole playlist in one tap, or pick the
  videos you want
- **aria2 speed pack** — an optional ~5 MB pack downloads in the background
  after install and speeds up large downloads; the APK itself stays small,
  and normal downloading works until it arrives
- **Scheduled downloads** — set a download to start later, for example at
  night on cheap data
- **Retry-all & durable queue** — failed downloads retry together, and the
  queue survives an app restart
- **Clear failure reasons** — when a download fails, Nabbo says why in plain
  English and what to do next

### Control

- **Configure before you download** — type, quality, subtitles, thumbnail
  and metadata up front, then pick the exact format with resolution, size,
  bitrate and codec shown
- **Subtitles & thumbnails** — download or embed subtitles; thumbnail and
  metadata embedding are off by default and yours to enable
- **Cookies support** — use cookies for sites that need a signed-in session;
  Nabbo never asks for your password
- **SponsorBlock** — skip sponsor segments where data is available
- **Custom commands** — run your own yt-dlp command templates for full control
- **Network controls** — mobile-data toggle, speed limit, proxy, concurrent
  fragments and retries

### Everyday use

- **In-app browser** — browse YouTube, Facebook, TikTok and Instagram inside
  Nabbo; the Download button lights up on the video you are watching
- **Floating download button** — a small Nabbo bubble over other apps: copy a
  link, tap the bubble, download
- **Share-sheet support** — “Download with Nabbo” in any app's Share menu,
  plus home-screen shortcuts
- **In-app player** — play downloaded video and audio inside Nabbo
- **Private vault** — hide downloads in app-private storage behind a PIN,
  invisible to the gallery and other apps
- **Fingerprint / PIN app lock** — optional lock for the whole app
- **Duplicate warning, vibration on finish, searchable history** — the small
  things, handled
- **English & বাংলা** interface, light/dark themes and dynamic colour
- **Small and free** — about 35 MB, no ads, no account, no subscription,
  every feature free

## Download

| File | For | Size |
| --- | --- | --- |
| [Nabbo-0.2.4-beta-arm64-v8a.apk](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-arm64-v8a.apk) | 64-bit phones (most modern phones) | 35.0 MB |
| [Nabbo-0.2.4-beta-armeabi-v7a.apk](https://github.com/saha-likhon/Nabbo/releases/download/v0.2.4-beta/Nabbo-0.2.4-beta-armeabi-v7a.apk) | 32-bit / older phones | 33.4 MB |

Both need **Android 8.0 or above**. If one says “App not installed”, try the
other. SHA-256 checksums are in `SHA256SUMS.txt` on the
[release page](https://github.com/saha-likhon/Nabbo/releases/tag/v0.2.4-beta).

Nabbo is not on the Google Play Store — downloader apps are restricted by
Play Store policy. Official places to get it:

- [GitHub Releases](https://github.com/saha-likhon/Nabbo/releases)
- [Official website](https://getnabbo.asf.run/)
- [BengalLaunch](https://bengallaunch.com/p/nabbo)
- [itch.io](https://rakeshsahalikhon.itch.io/nabbo)
- [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.sahalikhon.yoink%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fsaha-likhon%2FNabbo%22%2C%22author%22%3A%22saha-likhon%22%2C%22name%22%3A%22Nabbo%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D) — add Nabbo in Obtainium for automatic update
  notifications from GitHub Releases (pre-releases included, and the APK
  matching your phone's architecture is picked automatically)
- F-Droid submission is in review — not listed yet

## No install? Bot & website

- **Telegram bot** — [@nabdownloader_bot](https://t.me/nabdownloader_bot):
  send a link, choose video quality or MP3/M4A audio, and the file arrives
  in chat. Files up to 50 MB; for bigger files and full options, use the
  app. Bot site: [bot.getnabbo.asf.run](https://bot.getnabbo.asf.run/)
- **Website downloader** — [getnabbo.asf.run](https://getnabbo.asf.run/)
  downloads from Facebook, TikTok, Instagram and Pinterest right in the
  browser. Honestly: **YouTube does not work on the website** — for YouTube,
  use the app or the bot.

## How to use

1. Copy a video or audio link, or share it to Nabbo from another app.
2. Tap **Download** and set up the download: video, audio or command;
   quality; subtitles and thumbnail.
3. Pick the exact format — suggested merge, audio-only, or video with or
   without audio, with resolution and file size shown.
4. Tap download. Files save to `Download/Nabbo` by default; change the
   folder any time in Settings.

On first launch Nabbo asks only for the permissions downloading needs
(notifications, and storage on Android 8/9). You can say no — the app still
opens, and you can allow later in Settings.

## Supported sites & honest limits

Nabbo is powered by [yt-dlp](https://github.com/yt-dlp/yt-dlp), so it works
with 1,000+ sites. That said, honestly:

- Some sites change often; a link that worked yesterday may need an engine
  update. Nabbo updates its engine in the background.
- Private, paid, DRM-protected or login-walled content may not download,
  even with cookies.
- Fetching formats can take a few seconds, especially on slow networks.
- The website downloader cannot fetch YouTube (server IP blocked) — the app
  and bot are the YouTube route.
- This is a beta: expect rough edges, and please
  [report problems](https://github.com/saha-likhon/Nabbo/issues) with the
  link and what happened.

## FAQ

**Which APK should I download?** 64-bit for most phones from the last
several years; 32-bit for older phones. Both are the same app.

**Why is Nabbo not on the Google Play Store?** Downloader apps are
restricted by Play Store policy, so Nabbo is distributed directly through
GitHub Releases and its website. An F-Droid submission is in review.

**Where do my downloads go?** `Download/Nabbo` by default. Pick a custom
folder in Settings → Directory.

**Does Nabbo need an account?** No. No account, no ads, no subscription.

**A download failed. What can I do?** Nabbo shows the reason and the next
step. Check the link in a browser, try again on a stable connection, and
make sure the engine is up to date (Settings → About). If it still fails,
open an issue with the link.

**Is downloading legal?** That depends on the content and your local law.
Only download content you have the right to save, and respect creators and
copyright.

## Privacy

- No account, no ads, no third-party ad or tracking SDKs.
- Downloads happen on your phone; your links and files are not uploaded to a
  Nabbo server by the app.
- Cookies you add stay on your device and are only sent to the site they
  belong to.
- Optional downloads (the aria2 speed pack and yt-dlp engine updates) come
  from GitHub Releases.
- Full policy: [getnabbo.asf.run/privacy.html](https://getnabbo.asf.run/privacy.html)

## Building from source

Nabbo is **open source** under the [GPL-3.0 licence](LICENSE). The full
Android app source lives in this repository, alongside the website files.

You need JDK 17 and the Android SDK (compileSdk 35):

```bash
git clone https://github.com/saha-likhon/Nabbo.git
cd Nabbo
./gradlew :app:assembleGenericRelease   # the standard Nabbo build
./gradlew :app:assembleFdroidRelease    # F-Droid flavour
```

- **generic** — the build distributed from GitHub Releases and the website,
  with the pruned native bundle that keeps the APK around 35 MB.
- **fdroid** — the F-Droid flavour: full native bundle from Maven Central,
  and optional pack/engine downloads ask for consent first.

Release signing is optional: without a keystore the build still configures
and debug builds work. The native yt-dlp/FFmpeg/Python bundles come from
[youtubedl-android](https://github.com/yausername/youtubedl-android) on
Maven Central.

## Contributing

Bug reports, feature ideas and pull requests are welcome.

- Found a bug? [Open an issue](https://github.com/saha-likhon/Nabbo/issues)
  with the link, your Android version, and what happened.
- Want a feature? Open an issue and describe the problem it solves.
- Sending code? Keep changes focused, and make sure both flavours still
  build: `./gradlew :app:assembleGenericRelease :app:assembleFdroidRelease`.

If Nabbo helps you, a ⭐ on this repository helps other people find it.

## Support

Nabbo is free, and every feature stays free. If it helps you, you can
support development via **Send Money** with bKash or any bank app (Bangla
QR) on the [support page](https://getnabbo.asf.run/support) — in English
and বাংলা. Support is voluntary and goes directly toward development.
Thank you for supporting Nabbo.

## Credits

Nabbo stands on open-source work:

- [yt-dlp](https://github.com/yt-dlp/yt-dlp) — extracts and downloads media
  (The Unlicense)
- [youtubedl-android](https://github.com/yausername/youtubedl-android) —
  runs yt-dlp on Android (GPL-3.0)
- [FFmpeg](https://ffmpeg.org/) — merging, converting and embedding
  (LGPL/GPL)
- [aria2](https://aria2.github.io/) — the optional speed pack (GPL-2.0)

## Licence

Nabbo is free software under the **GNU General Public License v3.0** — see
[LICENSE](LICENSE). You may use, study, share and modify it under those
terms. Please do not use the Nabbo name or logo for a different downloader
app.

## Disclaimer

Nabbo is a tool for downloading media you have the right to access. The
developer is not responsible for how the app is used. Respect copyright,
creators, and the terms of the sites you use.

---

<div align="center">

Made in Bangladesh · বাংলাদেশে তৈরি — by
[Rakesh Saha Likhon](https://sahalikhon.is-a.dev/)

[Website](https://getnabbo.asf.run/) ·
[Releases](https://github.com/saha-likhon/Nabbo/releases) ·
[Issues](https://github.com/saha-likhon/Nabbo/issues) ·
[Bot](https://t.me/nabdownloader_bot) ·
[Support](https://getnabbo.asf.run/support)

</div>
