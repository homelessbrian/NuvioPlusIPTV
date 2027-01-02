# Themeprint

Nuvio's own fingerprints of a sound. It tells where a few seconds of an episode sound like other episodes, by the loudest places of the sound. The same files make the same fingerprints everywhere, so what one device learned another one knows. The ones Nuvio for Apple TV made with ShazamKit are read as well.

- `themeprint.c`: finds the points while the sound comes and writes them in the format described in `include/themeprint.h`, about 10 KB a minute.
- `themeprint_find.c`: looks for a few seconds among the sounds it knows, also where one of the two plays 4 % faster. In memory only, for the handful of sounds an episode is compared with.
- `shazam_file.c`: reads the file format of ShazamKit, which the older fingerprints are in, as the open source project [SongRec](https://github.com/marin-m/SongRec) describes it. Nothing of ShazamKit itself is here.
- `pffft`: a Fourier transform by Julien Pommier (FFTPACK license, in the file).
- `jni.c`: the way from `com.nuvio.tv.themeprint` to these.
