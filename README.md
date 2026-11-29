<p align="center"><img src="web/assets/logo.png" alt="ZeroPlayer logo" width="120"></p>
<p align="center"><img src="web/assets/banner.png" alt="ZeroPlayer" width="100%"></p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/Xito-Development/ZeroPlayer?label=download&color=19C37D&style=for-the-badge" alt="Download"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-19C37D?style=for-the-badge" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Windows-10%20%7C%2011-19C37D?style=for-the-badge" alt="Windows 10 | 11">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-19C37D?style=for-the-badge" alt="GPL-3.0"></a>
</p>

# ZeroPlayer

<p align="center">
  <a href="https://zeroplayer.pages.dev/#demo"><img src="web/assets/readme/demo-preview.gif" alt="ZeroPlayer demo" width="100%"></a><br>
  <b><a href="https://zeroplayer.pages.dev/#demo">▶ Watch the full demo (48 s, with sound)</a></b>
</p>

**Website:** https://zeroplayer.pages.dev/ · **Download:** https://zeroplayer.pages.dev/download/ · **Web Player:** https://zeroplayer.pages.dev/web-player/ · **License:** [GPL-3.0](LICENSE)

<p align="center"><img src="web/assets/screenshots.png" alt="ZeroPlayer on Windows, Android and the Web Player" width="100%"></p>

A video and music player for Android and Windows built on the **libVLC** engine, with a fresh
**Material You** interface: wallpaper-based colours, a wavy progress bar,
shape-morphing buttons and smooth transitions. Design inspired by [PixelPlayer](https://github.com/PixelPlayerHQ/PixelPlayer).

## Screenshots

| | |
|:---:|:---:|
| <img src="web/assets/readme/app-2-now-playing.jpg" alt="Now playing with living artwork"> **Living artwork & Liquid Glass** | <img src="web/assets/readme/d-lyrics.jpg" alt="Word-by-word lyrics"> **Word-by-word lyrics** |
| <img src="web/assets/readme/d-video-subs.jpg" alt="Video with subtitles"> **Plays almost any video, with subtitles** | <img src="web/assets/readme/app-3-stats.jpg" alt="Your stats on Windows"> **Your stats** |
| <img src="web/assets/readme/web-9-web-fullscreen.jpg" alt="Web Player in fullscreen"> **Web Player for your car's browser** | <img src="web/assets/readme/web-6-web-ytm.jpg" alt="Web Player YouTube Music tab"> **Mixes and search in the Web Player** |
| <img src="web/assets/readme/app-1-music.jpg" alt="Music library"> **Your music library** | <img src="web/assets/readme/d-settings.jpg" alt="Settings"> **Themes, accent colours and Liquid Glass** |

<p align="center">
  <img src="web/assets/readme/android-stats.jpg" alt="Your stats on Android" width="48%">
  <img src="web/assets/readme/android-lyrics-card.jpg" alt="Lyrics shared as an image" width="38%">
</p>
<p align="center"><sub>"Your stats" on Android · lyrics shared as an image</sub></p>

## Features

**New**
- **ZeroPlayer TV:** a new app for Android TV, Google TV and Fire TV. On the TV, open the Downloader app and type `zeroplayer.pages.dev/tv`. Then send anything from your phone with *Send to TV or speaker*.
- **Your YouTube Music account (optional):** liked songs, playlists, saved albums and artists, your home feed and history, in the app and in the Web Player. Import it all into ZeroPlayer with one tap.
- **Your stats:** minutes listened, listening streak, top songs and artists and the hours you listen most, for 7 days, 30 days, this year or all time.
- **Auto subtitles:** your phone listens to the video and writes subtitles offline (6 languages), with optional translation.
- **Living artwork** player background and more detailed **Liquid Glass** (the reflection follows your phone's tilt, or the mouse on Windows).
- **Share lyrics as an image**, and "Forgotten favorites" with songs you haven't played in weeks.
- **Web Player:** open https://zeroplayer.pages.dev/web-player/ in your car (Tesla), tablet or PC to control the phone's music or play music in the browser, with word-by-word lyrics, stats and a sleep timer.

**Video**
- Grid or list library, folders, sorting and "continue watching".
- Gestures: double tap to seek, swipe for brightness, volume and seeking (or to change video), hold to speed up.
- Skip intro button and "next episode" countdown (from file chapters or marked once per series).
- Audio tracks, subtitles (also from a file), delays, speed, aspect ratio, screen lock, chapters, A-B repeat, audio boost, equalizer.
- Picture-in-picture (system or in-app floating window), or keep listening with the screen off.
- Recognises the song playing in a video and opens it in your music app.
- Offline voice commands with a wake word ("Zero, pause" / "Cero, pausa") in 6 languages.

**Music**
- Songs, albums, artists, folders, favourites, playlists and history.
- Synced lyrics fetched automatically (LRCLIB or a local `.lrc` file), with on-device translation.
- Crossfade between songs, real-time spectrum analyzer and waveform.
- Expanding player tinted with the album cover colours.
- Reorderable queue, shuffle, repeat, sleep timer, equalizer.
- Background playback with lock-screen controls. Remembers your last queue.

**Internet**
- YouTube and 1000+ sites through yt-dlp (updates itself daily): play right away or download the video or the MP3.
- Share a link with ZeroPlayer from YouTube or your browser.
- SponsorBlock (official API, on Android and Windows): skips sponsors, intros and reminders automatically. Only a short piece of a hash of the video ID is sent, never the video itself. Also skips silent parts in songs.
- **ZeroPlayer TV** for Android TV, Google TV and Fire TV: a separate app made for the remote (your videos, live TV, YouTube) that also receives from your phone in original quality, no Chromecast needed. Chromecast still works too.

**Browse**
- Open any file or network stream (HTTP, HLS, RTSP…).
- Phone, SD card and USB folder browser.
- Local network: UPnP/DLNA servers and SMB, FTP, SFTP and NFS shares.

**Languages**: English, Español, Português, Français, Deutsch, Italiano.

## Windows

A Mac-style desktop version with the same engine: library, video and music player, YouTube links,
drag and drop, keyboard shortcuts (Space, ←/→, ↑/↓, F, M, Esc), a custom installer and automatic updates.

## Install

- **Android:** download `ZeroPlayer-arm64-v8a.apk` from **[Releases](../../releases/latest)** (or `armeabi-v7a` for phones older than 2017) and open it on your phone.
- **Windows:** download `ZeroPlayer-Setup.exe`. It installs without admin rights.

Both apps check this page for new versions and update themselves.

## Credits

- **ZeroPlayer is open source** under the [GPL-3.0](LICENSE). The libraries it uses and their licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- Playback engine: [libVLC](https://www.videolan.org/vlc/libvlc.html) by VideoLAN (LGPL 2.1). ZeroPlayer is not an official VideoLAN or VLC product.
- Internet links: [yt-dlp](https://github.com/yt-dlp/yt-dlp) (Unlicense). Uses SponsorBlock data from <https://sponsor.ajay.app/> ([CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)). Lyrics: [LRCLIB](https://lrclib.net).
- Windows version: [vlcj](https://github.com/caprica/vlcj) (GPL 3) and Compose Multiplatform.
- Design inspired by [PixelPlayer](https://github.com/PixelPlayerHQ/PixelPlayer) by theovilardo.
- Typeface: Google Sans Flex (SIL Open Font License 1.1).
- ZeroPlayer is an independent project, not affiliated with or endorsed by VideoLAN, Google or YouTube. YouTube and YouTube Music are trademarks of Google LLC.

## Source code

ZeroPlayer is free software (GPL-3.0) and all of its code is in this repository.

| Folder | What it is |
|---|---|
| `app/` | Android app (Kotlin, Jetpack Compose, libVLC) |
| `app/src/tv/` | ZeroPlayer TV (Android TV, Google TV, Fire TV): interface for the remote and the receiver for the phone (`./gradlew :app:assembleTvDebug`) |
| `desktop/` | Windows app (Kotlin, Compose Multiplatform, vlcj) and its installer (`desktop/installer`, Inno Setup) |
| `web/` | This website: landing page, download page, privacy policy and the Web Player (`web/web-player/`) |
| `functions/` | The Web Player relay (Cloudflare Pages Functions + D1), database schema in `cloudflare/` |
| `translate/` | Translation helpers (English, Español, Português, Français, Deutsch, Italiano) |

### Build it yourself

You need **JDK 17 or newer** and the **Android SDK** (Android Studio is the easiest way).

```bash
# Android (debug APK) and ZeroPlayer TV
./gradlew :app:assemblePhoneDebug
./gradlew :app:assembleTvDebug
# Windows app (run it, or build the app folder; the installer is built on Windows with Inno Setup)
./gradlew :desktop:run
./gradlew :desktop:createDistributable
```

Official releases are built and signed automatically with the project's own key, which is never stored in the code.
Your own builds use your debug key, so Android treats them as a different app signature: uninstall the official app
first, or change `applicationId`.

Bug reports and ideas are welcome in [Issues](../../issues). Found a security problem? Please report it privately:
see [SECURITY.md](SECURITY.md).

## Privacy

No account with us, no ads, no analytics and no trackers. Your library, history, stats and settings stay on your device; voice commands, auto subtitles and translations are processed on your phone. Online features (YouTube, lyrics, song recognition…) talk directly to the service you use, and the Web Player relay keeps only what's needed to connect your phone and browser, for a limited time.

Full details: **[Privacy policy](https://zeroplayer.pages.dev/privacy/)**

## Support the project

If you like ZeroPlayer, a ⭐ on this repository helps a lot: it's free, takes one second and helps more people discover the app.

<sub>Demo music: Robin Hustin x TobiMorrow - Light It Up (feat. Jex) [NCS Release]. Music provided by NoCopyrightSounds. Free Download/Stream: https://ncs.io/lightitup</sub>

<p align="center"><img src="web/assets/logo.png" alt="" width="96"></p>
