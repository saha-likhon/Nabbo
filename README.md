<div align="center">

<img src="assets/yoink-icon.png" width="128" alt="Yoink crow logo">

# Yoink

**A simple, fast video and audio downloader for Android.**
Paste a link, pick the quality, download — that's it.

[![Release](https://img.shields.io/github/v/release/saha-likhon/Yoink?include_prereleases&label=release)](https://github.com/saha-likhon/Yoink/releases)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-green.svg)](#installation)
[![Built with yt-dlp](https://img.shields.io/badge/engine-yt--dlp-red.svg)](https://github.com/yt-dlp/yt-dlp)

[**Download Yoink v0.1 Beta (APK, 64-bit)**](https://github.com/saha-likhon/Yoink/releases/download/v0.1.0-beta/Yoink-0.1.0-beta-arm64-v8a.apk) · [32-bit](https://github.com/saha-likhon/Yoink/releases/download/v0.1.0-beta/Yoink-0.1.0-beta-armeabi-v7a.apk)
· [All releases](https://github.com/saha-likhon/Yoink/releases)
· [Website](https://getyoink.asf.run/)
· [Report an issue](https://github.com/saha-likhon/Yoink/issues)

</div>

> **Beta notice:** Yoink is in public beta. The current build is v0.1 Beta for Android 8.0 and above; fetching a link can take a little time, and rough edges are expected. Bug reports are welcome.

## Features

- **Video downloader** — save MP4 (and other containers) in the quality you choose, up to 2160p where the source offers it
- **Audio downloader** — extract audio as MP3 or other formats, with quality options
- **Playlist downloads** — queue a whole playlist instead of one link at a time
- **Subtitles** — download and embed subtitles, including auto-generated captions where available
- **Share-sheet support** — send a link to Yoink from any app's Share menu
- **Queue with pause / resume / cancel**, plus a download history you can search
- **Custom commands** — run your own yt-dlp command templates for full control
- **SponsorBlock** — remove or mark sponsor segments automatically
- **Thumbnails & metadata** — embed cover art and tags into your files
- **Clip downloads** — save only the part of a video you need (start/end time)
- **Incognito mode** — downloads that leave no history behind
- **English & বাংলা** interface, light/dark themes and colour palettes

## Screenshots

Real captures from Yoink v0.1 Beta on Android — no mockups. Home · Set up download · Choose format · Downloads · History · Settings · Format · Custom command · Network · About.

<div align="center">
<img src="assets/screenshots/home.svg" width="170" alt="Yoink home screen — paste a video or audio link">
<img src="assets/screenshots/setup-download.svg" width="170" alt="Set up this download — type, format and quality options">
<img src="assets/screenshots/choose-format.svg" width="170" alt="Choose format — suggested, audio and video formats with sizes">
<img src="assets/screenshots/downloads.svg" width="170" alt="Downloads running with progress">
<img src="assets/screenshots/history.svg" width="170" alt="Download history with search and filters">
<img src="assets/screenshots/settings.svg" width="170" alt="Yoink settings">
<img src="assets/screenshots/format.svg" width="170" alt="Format settings — video, audio, subtitles and thumbnails">
<img src="assets/screenshots/custom-command.svg" width="170" alt="Custom yt-dlp command templates and shortcuts">
<img src="assets/screenshots/network.svg" width="170" alt="Network settings — fragments, retries and proxy">
<img src="assets/screenshots/about.svg" width="170" alt="About Yoink — version, support and credits">
</div>

## Download

| Version | File | Notes |
| --- | --- | --- |
| **v0.1 Beta** (latest beta) | [Yoink-0.1.0-beta-arm64-v8a.apk](https://github.com/saha-likhon/Yoink/releases/download/v0.1.0-beta/Yoink-0.1.0-beta-arm64-v8a.apk) | 64-bit arm64-v8a, 33.2 MB — most phones |
| **v0.1 Beta** | [Yoink-0.1.0-beta-armeabi-v7a.apk](https://github.com/saha-likhon/Yoink/releases/download/v0.1.0-beta/Yoink-0.1.0-beta-armeabi-v7a.apk) | 32-bit armeabi-v7a, 31.6 MB — older phones |

SHA-256 checksums are in [SHA256SUMS.txt](https://github.com/saha-likhon/Yoink/releases/download/v0.1.0-beta/SHA256SUMS.txt) on the release. 64-bit APK:

```
e3741fee11f9d78dfe37dc44971e12d3517224f91c504df2e7baf448dcbec594
```

Older and future builds live on the [Releases page](https://github.com/saha-likhon/Yoink/releases).

## Installation

1. Download the APK from the link above.
2. Open it and allow installs from your browser or file manager when Android asks.
3. Yoink needs **Android 8.0 or newer**. Use the 64-bit APK on most modern phones and the 32-bit APK on older phones.
4. Files save to `Download/Yoink` by default — you can change this in Settings.

Yoink is not on the Google Play Store; GitHub Releases is the only official download source.

## Usage

1. Copy a video or audio link, or share it to Yoink from another app.
2. Yoink fetches the title, thumbnail and available formats.
3. Choose **Video**, **Audio** or **Command**, pick a quality, and tap download.
4. Watch progress in the queue; pause, resume or cancel any time.

## Supported sites

Yoink is powered by [yt-dlp](https://github.com/yt-dlp/yt-dlp), so it works with the large list of sites yt-dlp supports — video platforms, social media, music sites and more. If a site changes and downloads break, updating the built-in engine from Settings usually fixes it.

Private, login-only or DRM-protected content will not download. Some sites may ask for cookies; Yoink can import a cookies file from Settings → Network.

## Settings overview

- **General** — notifications, configure-before-download, incognito, playlist and archive options, SponsorBlock
- **Directory** — separate folders for video/audio/commands, file-name templates
- **Format** — default quality, audio format, subtitles, remux, clip range
- **Network** — rate limit, proxy, concurrent fragments, cookies, IPv4
- **Look & feel** — theme, colour palette, dynamic colour, language (English / বাংলা / System)
- **About** — version, engine update, credits and links

## FAQ

**Is Yoink free?**
Yes — free and open source under GPL-3.0, with no subscription and no locked quality tiers.

**Why is the APK ~65 MB?**
Yoink bundles its whole engine (Python, yt-dlp and FFmpeg) so it works out of the box with no extra setup.

**Fetching takes a while. Is that normal?**
In this beta, yes — fetching can take a little time, especially on slower connections. Speeding this up is on the roadmap.

**A download failed. What can I try?**
Update the engine in Settings, check the link opens in a browser, and retry. If it still fails, open an [issue](https://github.com/saha-likhon/Yoink/issues) with the site name and the error text.

**Can I download anything I want?**
Only download content you have the rights to save, for personal use. See the disclaimer below.

## Building from source

Requirements: JDK 17, Android SDK 35, Gradle 8.9.

```bash
git clone https://github.com/saha-likhon/Yoink.git
cd Yoink
./gradlew assembleRelease
```

Package: `com.sahalikhon.yoink` · minSdk 26 · targetSdk 35 · Kotlin + Jetpack Compose (Material 3).

## Credits

Yoink stands on excellent open-source work:

- [yt-dlp](https://github.com/yt-dlp/yt-dlp) — the download engine
- [youtubedl-android](https://github.com/yausername/youtubedl-android) — yt-dlp, Python and FFmpeg on Android
- [FFmpeg](https://ffmpeg.org) — merging, converting and embedding

## Support

Yoink is free and ad-free. If it helps you, you can support its development: **[Support page](https://getyoink.asf.run/support)** — Send Money with the bKash app or any bank app (Bangla QR). · বাংলা: অ্যাপটি কাজে লাগলে সাপোর্ট পেজ থেকে Send Money করে পাশে থাকতে পারেন।

## License

Yoink is free software licensed under the [GNU General Public License v3.0](LICENSE).

## Disclaimer

Yoink is a general-purpose downloader for **personal use**. Download only content you own or have permission to save, and respect the terms of the sites you use and the rights of creators. The maintainer is not responsible for misuse of this app.

---

<div align="center">

Made by [Rakesh Saha Likhon](https://github.com/saha-likhon) · Video downloader · Audio downloader · MP3 · MP4 · Playlist · Subtitles · Android · yt-dlp

</div>
