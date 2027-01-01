# Fingerprints of a sound

Tells where a few seconds of an episode sound like other episodes, by the loudest places of the sound. The same files make the same fingerprints everywhere, so what one device learned another one knows. Nuvio for Apple TV reads them, and this app reads the ones made there.

- `sound_print.c`: finds the points while the sound comes and writes them in the format described in `include/shazam_file.h`, about 11 KB a minute.
- `sound_find.c`: looks for a few seconds among the sounds it knows. In memory only, for the handful of sounds an episode is compared with.
- `shazam_file.c`: reads and writes the file format of ShazamKit, as the open source project [SongRec](https://github.com/marin-m/SongRec) describes it. Nothing of ShazamKit itself is here.
- `pffft`: a Fourier transform by Julien Pommier (FFTPACK license, in the file).
- `jni.c`: the way from `com.nuvio.tv.openings` to these.
