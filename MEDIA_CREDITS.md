# Optional TV media features

The original integrated video and music experience for TV is the work of
[Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60)
by zoga2o3-ops and its contributors. The [original video screen history](https://github.com/zoga2o3-ops/Nuvio-One/commits/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeScreen.kt)
also credits samde. Thank you for bringing both experiences to Android TV.

## Source and modifications

On 2026-12-16 ghbarker adapted the following sources for Nuvio + IPTV.
The links identify the precise revision used. The original authors retain
their rights. These adaptations are distributed under the [GNU GPL v3](LICENSE).

| File in com/nuvio/tv/mediaextras | Original source | Changes |
| --- | --- | --- |
| LocalMusicRepository.kt | [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/LocalMusicRepository.kt) by zoga2o3-ops | On-demand MediaStore lookup for device and USB audio |
| MusicWebDav.kt | [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicWebDav.kt) by zoga2o3-ops | Profile-specific client, bounded responses and folder checks |
| MusicNavidrome.kt | [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicNavidrome.kt) by zoga2o3-ops | Profile-specific login, album pages and credential-free queue references |
| Song.kt | [BitChord](https://github.com/kushagrasinghx/BitChord) by Kushagra Singh and contributors, via [Nuvio One Models.kt](https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/music/bitchord/data/model/Models.kt) | Reduced song model for personal music |

[BitChord](https://github.com/kushagrasinghx/BitChord/blob/84e796cd9145d7e4f3ded092b40fcdda0d31b5b2/shared/src/commonMain/kotlin/com/music/bitchord/data/model/Models.kt)
also informed the Music design through Nuvio One. Its model file history includes
Kushagra Singh, Aaditya Srinivasan, Abhi, Galaxyyss, Kaaaaii, Kabir Singh Bhatia and penetratorcwl.

## Music port

On 2026-12-16 ghbarker adapted the
[Music TV sources](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music)
and the [BitChord sources carried by Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/music/bitchord)
for this project. The catalogue client, matching and lyrics work, models and
design originate in [BitChord](https://github.com/kushagrasinghx/BitChord) by
Kushagra Singh and contributors. The integrated Android TV screens, account
bridge, queue, Party, file services, server integration and their tests come
from Nuvio One by zoga2o3-ops and contributors. Original path links appear in
the Kotlin files. The adapted resources and phone pages under `music-tv`
correspond to [Nuvio One resources and assets](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main).

Nuvio + IPTV adaptations include independent enablement, profile and service
lifecycle, encrypted stores, media handoff, download ownership and a separate
personal file picker. The original source licenses and notices remain in effect.
The Schibsted Grotesk fonts retain their
[SIL Open Font License](music-tv/assets/licenses/schibsted_grotesk_OFL.txt).

## NuTube and shared playback engine

The NuTube screen, search, feeds, account controls, playback panels, caption
tools, preview, preferences, translations and associated tests come from
[Nuvio One at 54951ad](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube).
The storyboard decoder is adapted from [Nuvio One’s seek preview](https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/ui/screens/player/seekpreview/YouTubeStoryboardFrameSource.kt). The ported code identifies its original paths. The Gradle source selection,
Nuvio profile lifecycle, per-profile local storage, dedicated Media3 player
and in-memory manifest transport were integrated by ghbarker on 2026-12-16.

The TV build uses the [MediaServiceCore tree carried by Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/mediaservicecore)
from [SmartTube](https://github.com/yuliskov/SmartTube) by Yurii Liskov and contributors.
The TV APK includes the MediaServiceCore and SharedModules MIT licenses,
J2V8 license and Apache Commons IO license and notice under
`assets/licenses/mediaservicecore`. They retain their own terms.
See [the build instructions](optional-videos/README.md) for dependencies and limitations.

YouTube is a trademark of Google LLC. This project is independent and is not
affiliated with or endorsed by Google or YouTube.

## Source identification

The source label in NuTube uses Google LLC’s unmodified
[YouTube digital logo](https://brand.youtube/youtube-logo) from the
[official archive](https://www.gstatic.com/marketing-cms/52/7d/637fef5a4788a97747e6feabc4aa/youtube-logo.zip),
file `yt_logo_fullcolor_white_digital.png`. Its use is governed by the
[YouTube branding guidelines](https://developers.google.com/youtube/terms/branding-guidelines).
This is a third-party mark. Its use here conveys no endorsement or transfer of rights.
