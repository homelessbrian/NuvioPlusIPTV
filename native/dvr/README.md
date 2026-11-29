# On-device recording detection

The TV builds Comskip as an isolated PIE executable for each Android ABI. PackageManager extracts it as `libnuvio_comskip.so`, alongside the FFmpeg shared libraries already included by mpv-android-lib. The executable checks the FFmpeg major versions at startup. The decoder runs at background priority, with one decoding thread per core but one (up to four). It writes its process id and how far it has decoded to its working directory, so the recorder can pause it while something plays or records and show progress. Android terminates it if its parent process dies.

The source archives are unmodified snapshots. CMake verifies them before extraction. Gradle builds them with the same NDK and SDK CMake installation as the app. The corresponding license texts are also packaged in the APK.

| Component | Source |
| --- | --- |
| Comskip, by Erik Kaashoek and contributors | [0b0785b](https://github.com/erikkaashoek/Comskip/tree/0b0785b320dc15a3cf497a7ed6731a930debee94) |
| Argtable3, by Stewart Heitmann, Tom G. Huang and contributors | [8137dff](https://github.com/argtable/argtable3/tree/8137dff408a7964fefd66b131c29923d1191f0f0) |
| FFmpeg public headers and runtime | [The player's existing headers and version](../../app/src/main/cpp/seekthumb/ffmpeg/README.md) |

The recorder supplies a finished local media file or its own loopback playback URL for virtual pieces and network recordings. Comskip's private working directory holds its report and EDL. Only a completed scan consistent with the recording duration can publish markers. The video is never rewritten. A scan paused for playback or recording carries on where it stopped. One interrupted another way (a move, the app closing) stays queued and starts over when recording and playback are idle.
