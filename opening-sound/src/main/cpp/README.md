# Olaf

The part of [Olaf](https://github.com/JorenSix/Olaf) 4.1.2 (commit `464aaf0862aac7d8a03fef7172cac06ba5d08c9f`) that makes a sound's fingerprint, by Joren Six, under AGPL-3.0 (`LICENSE`). This app is under GPL-3.0, whose section 13 allows combining the two.

- `olaf`: Olaf's own files, unchanged. The database, the matcher and the command line are left out.
- `pffft`: the Fourier transform Olaf comes with, by Julien Pommier (FFTPACK license, in the file), with Olaf's own patch.
- `olaf_print.c`: hands Olaf the sound as it comes and writes the fingerprint in the format described in `include/olaf_print.h`, about 5 KB a minute.
- `olaf_find.c`: tells where a few seconds of an episode sound like other episodes, by their fingerprints. In memory only, for the handful of sounds an episode is compared with.
- `jni.c`: the way from `com.nuvio.tv.openings` to the two.

Nuvio for Apple TV can make the same fingerprints with the same files. Olaf's keys may change between its versions, so a new version needs a new format number and new fingerprints of everything in the shared database.
