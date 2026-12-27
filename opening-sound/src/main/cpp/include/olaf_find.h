// SPDX-License-Identifier: AGPL-3.0-or-later
// Tells where a few seconds of an episode sound like other episodes, by their fingerprints (olaf_print.h).
#ifndef OLAF_FIND_H
#define OLAF_FIND_H
#include "olaf_print.h"
#ifdef __cplusplus
extern "C" {
#endif

typedef struct Olaf_Finder Olaf_Finder;

typedef struct {
    /// The number the sound was added under.
    int sound;
    /// The time in it that sounds like the first moment of what was looked for, in seconds. It can be below zero.
    double time;
    /// How many points agree on that.
    int votes;
} Olaf_Hit;

/// NULL when there is no memory for it.
Olaf_Finder *olaf_finder_new(void);
void olaf_finder_free(Olaf_Finder *finder);
/// A piece of the sound with this number, which begins `start` seconds into it. False when it is no fingerprint.
bool olaf_finder_add(Olaf_Finder *finder, int sound, double start, const uint8_t *print, size_t bytes);
/// Looks for `seconds` from `from` on of what `heard` has (made with thinning 1). Writes at most `room` hits: the best of each
/// sound, others at least half as good, and the places of the last seconds, which go on with a few points only. So the calls
/// have to come in the order of the time, or olaf_finder_jump() in between.
size_t olaf_finder_look(Olaf_Finder *finder, const Olaf_Print *heard, double from, double seconds, Olaf_Hit *hits, size_t room);
void olaf_finder_jump(Olaf_Finder *finder);

#ifdef __cplusplus
}
#endif
#endif
