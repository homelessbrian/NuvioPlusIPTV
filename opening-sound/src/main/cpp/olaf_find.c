// SPDX-License-Identifier: AGPL-3.0-or-later
#include "olaf_find.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

enum {
    /// Steps of 8 ms in a second.
    SECOND = OLAF_PRINT_RATE / 128,
    /// Points alike by chance agree on no place. These many have to, over this much of the sound…
    VOTES = 5,
    SPREAD = SECOND / 4,
    /// …and only these many at a place they agreed on in the last seconds.
    MORE_VOTES = 2,
    PATIENCE = 6 * SECOND,
    /// As Olaf does it: a key's lowest bits are its duration, which may differ a little.
    NEAR = 4,
    /// The places that count as the same.
    SAME = 2,
    MOST_PLACES = 32,
};

typedef struct {
    uint64_t key;
    int32_t time, sound;
} Known;

typedef struct {
    int32_t sound, shift, at;
} Vote;

struct Olaf_Finder {
    Known *known;
    size_t known_count;
    bool isSorted;
    Vote *votes;
    size_t count, room;
    /// Where the sound was the same in the last seconds; `at` is when.
    Vote places[MOST_PLACES];
    size_t place_count;
};

Olaf_Finder *olaf_finder_new(void) { return calloc(1, sizeof(Olaf_Finder)); }

void olaf_finder_free(Olaf_Finder *finder) {
    if (!finder) return;
    free(finder->known);
    free(finder->votes);
    free(finder);
}

bool olaf_finder_add(Olaf_Finder *finder, int sound, double start, const uint8_t *print, size_t bytes) {
    const uint8_t *end = print + bytes;
    if (bytes < 12 || memcmp(print, "OLF\1", 4) || !isfinite(start) || fabs(start) > 1e6) return false;
    int32_t offset = (int32_t)round(start * SECOND);
    uint32_t left = 0;
    for (int i = 0; i < 4; i++) left |= (uint32_t)print[8 + i] << 8 * i;
    // Each point takes three bytes at least.
    if (left > bytes / 3) return false;
    Known *known = realloc(finder->known, (finder->known_count + left + 1) * sizeof *known);
    if (!known) return false;
    finder->known = known;
    size_t at = finder->known_count;
    uint64_t key = 0;
    for (print += 12; left; left--) {
        uint64_t more = 0;
        bool goes = true;
        for (int shift = 0; goes && print < end && shift < 35; shift += 7) {
            more |= (uint64_t)(*print & 127) << shift;
            goes = *print++ & 128;
        }
        key += more;
        if (goes || end - print < 2) return false;
        known[at++] = (Known){ key, offset + (print[0] | print[1] << 8), sound };
        print += 2;
    }
    if (print != end) return false;
    finder->known_count = at;
    finder->isSorted = false;
    return true;
}

static int by_key(const void *a, const void *b) {
    uint64_t x = ((const Known *)a)->key, y = ((const Known *)b)->key;
    return (x > y) - (x < y);
}

static int by_place(const void *a, const void *b) {
    const Vote *x = a, *y = b;
    if (x->sound != y->sound) return (x->sound > y->sound) - (x->sound < y->sound);
    if (x->shift != y->shift) return (x->shift > y->shift) - (x->shift < y->shift);
    return (x->at > y->at) - (x->at < y->at);
}

/// Every known point alike.
static bool vote(Olaf_Finder *finder, uint64_t key, int32_t at) {
    uint64_t least = key > NEAR ? key - NEAR : 0;
    size_t low = 0, high = finder->known_count;
    while (low < high) {
        size_t middle = (low + high) / 2;
        if (finder->known[middle].key < least) low = middle + 1; else high = middle;
    }
    for (; low < finder->known_count && finder->known[low].key <= key + NEAR; low++) {
        if (finder->count == finder->room) {
            size_t room = finder->room ? finder->room * 2 : 1024;
            Vote *votes = realloc(finder->votes, room * sizeof *votes);
            if (!votes) return false;
            finder->votes = votes;
            finder->room = room;
        }
        finder->votes[finder->count++] = (Vote){ finder->known[low].sound, at - finder->known[low].time, at };
    }
    return true;
}

/// The votes of the points between these two times.
static bool ask(Olaf_Finder *finder, const Olaf_Print *heard, int32_t from, int32_t to) {
    finder->count = 0;
    if (!finder->isSorted && finder->known_count) {
        qsort(finder->known, finder->known_count, sizeof *finder->known, by_key);
        finder->isSorted = true;
    }
    size_t points;
    const uint64_t *all = olaf_print_points(heard, &points);
    for (size_t i = 0; i < points; i++) {
        int32_t at = (int32_t)(all[i] & OLAF_PRINT_TIME_MASK);
        if (at >= from && at < to && !vote(finder, all[i] >> OLAF_PRINT_TIME_BITS, at)) return false;
    }
    return true;
}

static int agreeing(const Olaf_Finder *finder, int32_t sound, int32_t shift) {
    int votes = 0;
    for (size_t i = 0; i < finder->count; i++) {
        votes += finder->votes[i].sound == sound && abs(finder->votes[i].shift - shift) <= SAME;
    }
    return votes;
}

/// The next place in the sorted votes from `first` on that enough points agree on. Returns the vote to go on with.
static size_t next_place(const Vote *all, size_t count, size_t first, Vote *place, int *votes) {
    *votes = 0;
    for (size_t last = first; last < count; last++) {
        while (all[first].sound != all[last].sound || all[last].shift - all[first].shift > SAME) {
            if (*votes) return last;
            first++;
        }
        int some = (int)(last - first + 1);
        if (some < VOTES || some <= *votes) continue;
        int32_t earliest = INT32_MAX, latest = INT32_MIN;
        int64_t sum = 0;
        for (size_t i = first; i <= last; i++) {
            if (all[i].at < earliest) earliest = all[i].at;
            if (all[i].at > latest) latest = all[i].at;
            sum += all[i].shift;
        }
        if (latest - earliest < SPREAD) continue;
        *place = (Vote){ all[last].sound, (int32_t)round((double)sum / some), 0 };
        *votes = some;
    }
    return count;
}

static int by_votes(const void *a, const void *b) {
    const Olaf_Hit *x = a, *y = b;
    return x->sound != y->sound ? (x->sound > y->sound) - (x->sound < y->sound) : (y->votes > x->votes) - (y->votes < x->votes);
}

static void follow(Olaf_Finder *finder, Vote place) {
    size_t at = 0;
    while (at < finder->place_count && !(finder->places[at].sound == place.sound && abs(finder->places[at].shift - place.shift) <= SAME)) at++;
    if (at == MOST_PLACES) return;
    if (at == finder->place_count) finder->place_count++;
    finder->places[at] = place;
}

size_t olaf_finder_look(Olaf_Finder *finder, const Olaf_Print *heard, double from, double seconds, Olaf_Hit *hits, size_t room) {
    int32_t begin = (int32_t)round(from * SECOND), end = (int32_t)round((from + seconds) * SECOND);
    if (!finder->known_count || !ask(finder, heard, begin, end)) return 0;
    qsort(finder->votes, finder->count, sizeof *finder->votes, by_place);
    size_t found = 0, places = 0;
    for (size_t at = 0; at < finder->place_count; at++) {
        if (finder->places[at].at >= begin - PATIENCE) finder->places[places++] = finder->places[at];
    }
    finder->place_count = places;
    for (size_t next = 0; next < finder->count && found < room;) {
        Vote place;
        int votes;
        next = next_place(finder->votes, finder->count, next, &place, &votes);
        if (votes) hits[found++] = (Olaf_Hit){ place.sound, (double)(begin - place.shift) / SECOND, votes };
    }
    qsort(hits, found, sizeof *hits, by_votes);
    // The first one of each sound is its best.
    size_t kept = 0;
    int best = 0;
    for (size_t i = 0, sound = 0; i < found; i++) {
        if (!i || hits[i].sound != (int)sound) best = hits[i].votes;
        sound = (size_t)hits[i].sound;
        if (2 * hits[i].votes >= best) hits[kept++] = hits[i];
    }
    for (size_t at = 0; at < places && kept < room; at++) {
        Vote *place = &finder->places[at];
        double time = (double)(begin - place->shift) / SECOND;
        bool isThere = false;
        for (size_t i = 0; i < kept; i++) isThere |= hits[i].sound == place->sound && fabs(hits[i].time - time) * SECOND <= SAME;
        int votes = isThere ? 0 : agreeing(finder, place->sound, place->shift);
        if (votes >= MORE_VOTES) hits[kept++] = (Olaf_Hit){ place->sound, time, votes };
    }
    for (size_t i = 0; i < kept; i++) follow(finder, (Vote){ hits[i].sound, begin - (int32_t)round(hits[i].time * SECOND), begin });
    return kept;
}

void olaf_finder_jump(Olaf_Finder *finder) { finder->place_count = 0; }
