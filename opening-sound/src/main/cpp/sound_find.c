// SPDX-License-Identifier: GPL-3.0-or-later
#include "sound_find.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "shazam_file.h"

#ifndef TOLERANCE
#define TOLERANCE 2
#endif
#ifndef CHANCE
#define CHANCE 1e-7
#endif
#ifndef CHANCE_ON
#define CHANCE_ON 2e-2
#endif

enum {
    SECOND = SOUND_PRINT_RATE / SOUND_PRINT_STEP,
    PITCHES = 4096,
    /// The pitch of 0: 250 Hz, in quarters of a bin.
    LOWEST = 128,
    /// What a pitch may be off, in quarters of a bin…
    NEAR = TOLERANCE,
    /// …and a time, in steps.
    SAME = 1,
    /// Points alike by chance agree on no place. At least these many have to, over this much of the sound…
    VOTES = 5,
    SPREAD = SECOND / 2,
    /// …and only these many at a place they agreed on in the last seconds, if it is still at least a quarter of what it had there:
    /// music of the same beat agrees a little anywhere.
    MORE_VOTES = 2,
    LEFT = 4,
    PATIENCE = 6 * SECOND,
    MOST_PLACES = 32,
};

/// How much faster than the known sound it may play: as it is, and from 23.976 to 25 frames a second (PAL) or back.
static const double SPEEDS[] = { 1, 25 * 1001 / 24000.0, 24000 / 1001.0 / 25 };

typedef struct {
    int32_t time;
    uint16_t pitch, sound;
} Known;

/// One of the sounds, and where its places are among all of them.
typedef struct {
    int number;
    int32_t first, last;
    size_t begin, count, votes;
} Sound;

typedef struct {
    int32_t place, at;
} Vote;

/// Where the sound was the same in the last seconds: its time less the one here, when, and with how many votes.
typedef struct {
    int number;
    int32_t shift, at;
    int votes;
} Place;

struct Sound_Finder {
    Known *known;
    size_t known_count;
    Sound *sounds;
    size_t sound_count;
    /// Where the points of each pitch begin, once they are sorted.
    uint32_t first[PITCHES + 1];
    bool isSorted;
    Vote *votes;
    size_t count, room;
    /// How many votes each place got.
    uint16_t *places;
    size_t places_room;
    Place last[MOST_PLACES];
    size_t last_count;
};

Sound_Finder *sound_finder_new(void) { return calloc(1, sizeof(Sound_Finder)); }

void sound_finder_free(Sound_Finder *finder) {
    if (!finder) return;
    free(finder->known);
    free(finder->sounds);
    free(finder->votes);
    free(finder->places);
    free(finder);
}

static Sound *sound_of(Sound_Finder *finder, int number) {
    for (size_t i = 0; i < finder->sound_count; i++) {
        if (finder->sounds[i].number == number) return &finder->sounds[i];
    }
    if (finder->sound_count > UINT16_MAX) return NULL;
    Sound *sounds = realloc(finder->sounds, (finder->sound_count + 1) * sizeof *sounds);
    if (!sounds) return NULL;
    finder->sounds = sounds;
    sounds[finder->sound_count] = (Sound){ .number = number, .first = INT32_MAX, .last = INT32_MIN };
    return &sounds[finder->sound_count++];
}

bool sound_finder_add(Sound_Finder *finder, int number, double start, const uint8_t *print, size_t bytes) {
    if (!isfinite(start) || fabs(start) > 1e5) return false;
    size_t count;
    Sound_Point *points = sound_print_read(print, bytes, &count);
    if (!points) points = shazam_file_read(print, bytes, &count);
    if (!points) return false;
    Known *known = realloc(finder->known, (finder->known_count + count + 1) * sizeof *known);
    if (known) finder->known = known;
    Sound *sound = known ? sound_of(finder, number) : NULL;
    if (sound) {
        int32_t offset = (int32_t)round(start * SECOND);
        for (size_t i = 0; i < count; i++) {
            int32_t time = offset + points[i].time;
            known[finder->known_count++] = (Known){ time, points[i].pitch, (uint16_t)(sound - finder->sounds) };
            if (time < sound->first) sound->first = time;
            if (time > sound->last) sound->last = time;
        }
        finder->isSorted = false;
    }
    free(points);
    return sound != NULL;
}

static int by_pitch(const void *a, const void *b) {
    const Known *x = a, *y = b;
    return (x->pitch > y->pitch) - (x->pitch < y->pitch);
}

static void sort(Sound_Finder *finder) {
    if (finder->isSorted) return;
    qsort(finder->known, finder->known_count, sizeof *finder->known, by_pitch);
    for (uint32_t pitch = 0, at = 0; pitch <= PITCHES; pitch++) {
        while (at < finder->known_count && finder->known[at].pitch < pitch) at++;
        finder->first[pitch] = at;
    }
    finder->isSorted = true;
}

/// How long this much of the heard sound is in the known ones.
static int32_t stretched(int32_t length, double speed) { return (int32_t)ceil(length * speed); }

/// The points of the heard sound in `length` after `from` vote for every known one alike. A place is where in the sound `from` is.
static bool ask(Sound_Finder *finder, const Sound_Print *heard, int32_t from, int32_t length, double speed) {
    int32_t span = stretched(length, speed);
    size_t all = 0;
    for (size_t i = 0; i < finder->sound_count; i++) {
        Sound *sound = &finder->sounds[i];
        sound->begin = all;
        // One more at each end, for the places next to it.
        sound->count = sound->first > sound->last ? 0 : (size_t)(sound->last - sound->first + span) + 2;
        sound->votes = 0;
        all += sound->count;
    }
    if (all > finder->places_room) {
        uint16_t *places = realloc(finder->places, all * sizeof *places);
        if (!places) return false;
        finder->places = places;
        finder->places_room = all;
    }
    memset(finder->places, 0, all * sizeof *finder->places);
    finder->count = 0;
    sort(finder);
    size_t count;
    const Sound_Point *points = sound_print_points(heard, &count);
    // The last ones are mostly what is asked for.
    size_t begin = count;
    while (begin > 0 && points[begin - 1].time >= from) begin--;
    for (size_t i = begin; i < count && points[i].time < from + length; i++) {
        int pitch = (int)lround((points[i].pitch + LOWEST) / speed) - LOWEST;
        if (pitch < 0 || pitch >= PITCHES) continue;
        int low = pitch - NEAR, high = pitch + NEAR + 1;
        uint32_t at = finder->first[low < 0 ? 0 : low], end = finder->first[high > PITCHES ? PITCHES : high];
        if (finder->count + (end - at) > finder->room) {
            size_t room = (finder->count + (end - at)) * 2;
            Vote *votes = realloc(finder->votes, room * sizeof *votes);
            if (!votes) return false;
            finder->votes = votes;
            finder->room = room;
        }
        int32_t since = (int32_t)((points[i].time - from) * speed);
        for (; at < end; at++) {
            Sound *sound = &finder->sounds[finder->known[at].sound];
            size_t place = sound->begin + (size_t)(finder->known[at].time - sound->first + span - since);
            sound->votes++;
            if (finder->places[place] < UINT16_MAX) finder->places[place]++;
            finder->votes[finder->count++] = (Vote){ (int32_t)place, since };
        }
    }
    return true;
}

/// The fewest votes for one place that come by chance less often than `chance`, when `mean` of them do anyway.
static int fewest(double mean, double chance) {
    double one = exp(-mean);
    int votes = 1;
    // Past the mean each is less than half as likely as the one before, soon enough for this.
    while (votes < 1000 && (votes <= 2 * mean || one * mean / votes * 2 > chance)) {
        one *= mean / votes++;
    }
    return votes;
}

/// The votes next to each other at this place.
static int around(const uint16_t *places, size_t at) { return places[at - 1] + places[at] + places[at + 1]; }

/// Whether the votes for a place come from more than one moment. `middle` gets where they are on average.
static bool isSpread(const Sound_Finder *finder, size_t place, double *middle) {
    int32_t earliest = INT32_MAX, latest = INT32_MIN;
    double sum = 0;
    int count = 0;
    for (size_t i = 0; i < finder->count; i++) {
        Vote vote = finder->votes[i];
        if ((size_t)vote.place + SAME < place || (size_t)vote.place > place + SAME) continue;
        if (vote.at < earliest) earliest = vote.at;
        if (vote.at > latest) latest = vote.at;
        sum += vote.place;
        count++;
    }
    *middle = count ? sum / count : (double)place;
    return latest - earliest >= SPREAD;
}

static int by_votes(const void *a, const void *b) {
    const Sound_Hit *x = a, *y = b;
    return (y->votes > x->votes) - (y->votes < x->votes);
}

static void follow(Sound_Finder *finder, Place place) {
    size_t at = 0;
    while (at < finder->last_count && !(finder->last[at].number == place.number && abs(finder->last[at].shift - place.shift) <= 2 * SAME)) at++;
    if (at == MOST_PLACES) return;
    if (at == finder->last_count) finder->last_count++;
    // The best ones are forgotten slowly.
    else if (place.votes < finder->last[at].votes * 7 / 8) place.votes = finder->last[at].votes * 7 / 8;
    finder->last[at] = place;
}

static size_t look(Sound_Finder *finder, const Sound_Print *heard, int32_t begin, int32_t length, double speed, Sound_Hit *hits, size_t room) {
    size_t kept = 0;
    if (!ask(finder, heard, begin, length, speed)) return 0;
    for (size_t i = 0; i < finder->sound_count && kept < room; i++) {
        const Sound *sound = &finder->sounds[i];
        if (!sound->votes) continue;
        const uint16_t *places = finder->places + sound->begin;
        // The place at 0 is the one where `from` is this much before the sound's first point.
        int32_t zero = sound->first - stretched(length, speed);
        double range = (double)sound->count, mean = (double)sound->votes * (2 * SAME + 1) / range;
        int least = fewest(mean, CHANCE / range);
        if (least < VOTES) least = VOTES;
        size_t before = kept;
        for (size_t at = 1; at + 1 < sound->count && kept < room; at++) {
            int votes = around(places, at);
            // The best one of those next to each other.
            if (votes < least || (at > 1 && around(places, at - 1) >= votes) || (at + 2 < sound->count && around(places, at + 1) > votes)) continue;
            double middle;
            if (!isSpread(finder, sound->begin + at, &middle)) continue;
            hits[kept++] = (Sound_Hit){ sound->number, (middle - (double)sound->begin + zero) / SECOND, votes };
        }
        // The first one is its best.
        size_t found = kept - before;
        qsort(hits + before, found, sizeof *hits, by_votes);
        kept = before;
        for (size_t k = 0; k < found; k++) {
            if (2 * hits[before + k].votes >= hits[before].votes) hits[kept++] = hits[before + k];
        }
        // At another speed it is a little further on each time.
        if (speed != 1) continue;
        least = fewest(mean, CHANCE_ON);
        if (least < MORE_VOTES) least = MORE_VOTES;
        for (size_t at = 0; at < finder->last_count && kept < room; at++) {
            const Place *place = &finder->last[at];
            int64_t here = (int64_t)begin - place->shift - zero;
            if (place->number != sound->number || here < 1 || here + 1 >= (int64_t)sound->count) continue;
            bool isThere = false;
            for (size_t k = before; k < kept; k++) isThere |= fabs(begin - place->shift - hits[k].time * SECOND) <= 2 * SAME;
            int votes = around(places, (size_t)here);
            if (!isThere && votes >= least && votes * LEFT >= place->votes) hits[kept++] = (Sound_Hit){ sound->number, (double)(begin - place->shift) / SECOND, votes };
        }
    }
    return kept;
}

size_t sound_finder_look(Sound_Finder *finder, const Sound_Print *heard, double from, double seconds, Sound_Hit *hits, size_t room) {
    if (!isfinite(from) || !(seconds > 0 && seconds < 1000)) return 0;
    int32_t begin = (int32_t)round(from * SECOND), length = (int32_t)round(seconds * SECOND);
    size_t known = 0;
    for (size_t at = 0; at < finder->last_count; at++) {
        if (finder->last[at].at >= begin - PATIENCE) finder->last[known++] = finder->last[at];
    }
    finder->last_count = known;
    if (!finder->known_count) return 0;
    size_t kept = look(finder, heard, begin, length, SPEEDS[0], hits, room);
    for (size_t i = 0; i < kept; i++) follow(finder, (Place){ hits[i].sound, begin - (int32_t)round(hits[i].time * SECOND), begin, hits[i].votes });
    for (size_t i = 1; i < sizeof SPEEDS / sizeof *SPEEDS && !kept; i++) kept = look(finder, heard, begin, length, SPEEDS[i], hits, room);
    return kept;
}

void sound_finder_jump(Sound_Finder *finder) { finder->last_count = 0; }
