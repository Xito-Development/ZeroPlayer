# Third-party software

ZeroPlayer is licensed under the **GNU General Public License v3.0 or later** (see [LICENSE](LICENSE)).
It is built on the work of these projects, each under its own license:

| Component | Used in | License |
|---|---|---|
| [libVLC](https://www.videolan.org/vlc/libvlc.html) (VideoLAN) | Android, Windows | LGPL-2.1-or-later |
| [vlcj](https://github.com/caprica/vlcj) (Caprica Software) | Windows | GPL-3.0 |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Android | Unlicense |
| [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (with FFmpeg) | Android | GPL-3.0 (FFmpeg: LGPL/GPL) |
| [Vosk](https://alphacephei.com/vosk/) speech recognition | Android | Apache-2.0 |
| [Jetpack Compose and AndroidX](https://developer.android.com/jetpack) | Android | Apache-2.0 |
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) | Windows | Apache-2.0 |
| [Kotlin coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Android, Windows | Apache-2.0 |
| [Coil](https://github.com/coil-kt/coil) | Android | Apache-2.0 |
| [OkHttp](https://github.com/square/okhttp) | Android | Apache-2.0 |
| [Haze](https://github.com/chrisbanes/haze) | Android, Windows | Apache-2.0 |
| [MaterialKolor](https://github.com/jordond/MaterialKolor) | Android, Windows | MIT |
| [ZXing](https://github.com/zxing/zxing) | Android | Apache-2.0 |
| [JNA](https://github.com/java-native-access/jna) | Android, Windows | LGPL-2.1 or Apache-2.0 |
| [LWJGL](https://www.lwjgl.org/) (native file dialogs) | Windows | BSD-3-Clause |
| [JSON-java](https://github.com/stleary/JSON-java) | Windows | Public domain |
| [Google ML Kit](https://developers.google.com/ml-kit) (translation, language ID) | Android | Google ML Kit Terms (proprietary) |
| Google Sans Flex typeface | Android, Windows | SIL Open Font License 1.1 |

Online services used by some features (YouTube, LRCLIB and other lyrics providers, Shazam, SponsorBlock,
ListenBrainz, Discord, song.link) belong to their owners. See the [privacy policy](https://zeroplayer.pages.dev/privacy/).

### Data

Uses SponsorBlock data licensed used under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)
from <https://sponsor.ajay.app/>. ZeroPlayer reads it through the official SponsorBlock API, sending only the first
4 characters of the SHA-256 hash of each video ID.

## Additional permission (GPL-3.0 section 7)

As an additional permission, the copyright holder of ZeroPlayer allows the Android app to be combined and
distributed with the Google ML Kit libraries listed above, even though they are not under a GPL-compatible
license. This permission applies only to those libraries.

## Trademarks

ZeroPlayer is an independent project. It is not affiliated with, endorsed by or sponsored by VideoLAN, Google,
YouTube, Discord, Shazam or Spotify. VLC is a trademark of VideoLAN. YouTube and YouTube Music are trademarks
of Google LLC. All other trademarks belong to their respective owners.
