// SPDX-License-Identifier: GPL-3.0-or-later
// Tells where a few seconds sound like the sounds it knows, by their fingerprints (sound_print.h).
#ifndef SOUND_FIND_H
#define SOUND_FIND_H
#include "sound_print.h"
#ifdef __cplusplus
extern "C" {
#endif

typedef struct Sound_Finder Sound_Finder;

typedef struct {
    /// The number the sound was added under.
    int sound;
    /// The time in it that sounds like the first moment of what was looked for, in seconds. It can be below zero.
    double time;
    /// How many points agree on that.
    int votes;
} Sound_Hit;

/// NULL when there is no memory for it.
Sound_Finder *sound_finder_new(void);
void sound_finder_free(Sound_Finder *finder);
/// A piece of the sound with this number, which begins `start` seconds into it. It can be in the format of
/// shazam_file.h as well. False when it is no fingerprint.
bool sound_finder_add(Sound_Finder *finder, int sound, double start, const uint8_t *print, size_t bytes);
/// Looks for `seconds` from `from` on of what `heard` has. Writes at most `room` hits: the best of each sound, others at least
/// half as good, and the places of the last seconds, which go on with fewer points. So the calls have to come in the order of
/// the time, or sound_finder_jump() in between.
/// What isn't there as it was made is looked for at the speed of 25 frames a second instead of 23.976 (PAL) as well, and back.
size_t sound_finder_look(Sound_Finder *finder, const Sound_Print *heard, double from, double seconds, Sound_Hit *hits, size_t room);
void sound_finder_jump(Sound_Finder *finder);

#ifdef __cplusplus
}
#endif
#endif
