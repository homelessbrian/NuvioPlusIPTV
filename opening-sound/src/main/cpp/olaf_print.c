// SPDX-License-Identifier: AGPL-3.0-or-later
#include "olaf_print.h"

#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "olaf_config.h"
#include "olaf_features.h"
#include "olaf_window.h"
#include "pffft.h"

enum { HEAD = 12, TIMES = 1 << 16, LONGEST = 1 << 29 };
_Static_assert(OLAF_PRINT_RATE == 16000, "The format's step is 8 ms: 128 samples.");

/// The points: the 34-bit key above, the time below. The format has 16 bits for it, what is heard in one go can be longer.
typedef struct {
    uint64_t *all;
    size_t count, room;
} Points;

struct Olaf_Print {
    int thinning;
    Olaf_Config *config;
    Olaf_Features *features;
    Olaf_Feature_Reader input;
    PFFFT_Setup *fft;
    const float *window;
    /// One block of sound. New samples fill its last hop, then all of it moves by one.
    float *sound, *windowed, *spectrum;
    size_t filled;
    /// Olaf takes its first block after the second hop.
    bool hasFirstHop, hasFailed;
    Points points;
};

static bool add(Points *points, uint64_t point) {
    if (points->count == points->room) {
        size_t room = points->room ? points->room * 2 : 2048;
        uint64_t *all = realloc(points->all, room * sizeof *all);
        if (!all) return false;
        points->all = all;
        points->room = room;
    }
    points->all[points->count++] = point;
    return true;
}

bool olaf_print_keeps(uint64_t key, int thinning) {
    key ^= key >> 17;
    key *= 0xed5ad4bbac4c1b51ULL;
    key ^= key >> 29;
    key *= 0x31848babac4c1b51ULL;
    key ^= key >> 32;
    return thinning < 2 || key % (uint64_t)thinning == 0;
}

Olaf_Print *olaf_print_new(int thinning) {
    if (thinning < 1 || thinning > 255) return NULL;
    Olaf_Print *print = calloc(1, sizeof *print);
    if (!print) return NULL;
    print->thinning = thinning;
    print->config = olaf_config_default();
    if (!print->config) goto failed;
    size_t block = (size_t)print->config->audioBlockSize, bytes = olaf_features_bytes(print->config);
    void *memory = bytes ? malloc(bytes) : NULL;
    if (!memory) goto failed;
    print->features = olaf_features_bind(memory, bytes, print->config, &print->input);
    if (!print->features) {
        free(memory);
        goto failed;
    }
    print->window = olaf_fft_window((int)block);
    print->fft = pffft_new_setup((int)block, PFFFT_REAL);
    print->sound = calloc(block, sizeof(float));
    print->windowed = pffft_aligned_malloc(block * sizeof(float));
    print->spectrum = pffft_aligned_malloc(block * sizeof(float));
    if (!print->window || !print->fft || !print->sound || !print->windowed || !print->spectrum) goto failed;
    return print;
failed:
    olaf_print_free(print);
    return NULL;
}

void olaf_print_free(Olaf_Print *print) {
    if (!print) return;
    free(print->features);
    if (print->config) olaf_config_destroy(print->config);
    if (print->fft) pffft_destroy_setup(print->fft);
    pffft_aligned_free(print->windowed);
    pffft_aligned_free(print->spectrum);
    free(print->sound);
    free(print->points.all);
    free(print);
}

/// Everything Olaf can tell from what it has been given.
static bool take(Olaf_Print *print) {
    Olaf_Feature_Batch batch;
    Olaf_Status status;
    while ((status = olaf_features_next(print->features, &batch)) == OLAF_READY) {
        for (size_t i = 0; i < batch.fingerprint_count; i++) {
            Olaf_Fingerprint point = batch.fingerprints[i];
            uint64_t key = olaf_fp_extractor_hash(point);
            if (point.timeIndex1 < 0 || point.timeIndex1 >= LONGEST || !olaf_print_keeps(key, print->thinning)) continue;
            if (!add(&print->points, key << OLAF_PRINT_TIME_BITS | (uint64_t)point.timeIndex1)) return false;
        }
    }
    return status != OLAF_ERROR;
}

/// The block as it is now.
static bool transform(Olaf_Print *print) {
    size_t block = (size_t)print->config->audioBlockSize;
    for (size_t i = 0; i < block; i++) print->windowed[i] = print->sound[i] * print->window[i];
    pffft_transform_ordered(print->fft, print->windowed, print->spectrum, NULL, PFFFT_FORWARD);
    print->input.frames = print->spectrum;
    print->input.count = 1;
    return take(print);
}

bool olaf_print_hear(Olaf_Print *print, const float *samples, size_t count) {
    size_t block = (size_t)print->config->audioBlockSize, hop = (size_t)print->config->audioStepSize;
    while (count && !print->hasFailed) {
        size_t some = hop - print->filled < count ? hop - print->filled : count;
        memcpy(print->sound + block - hop + print->filled, samples, some * sizeof(float));
        print->filled += some;
        samples += some;
        count -= some;
        if (print->filled < hop) break;
        if (print->hasFirstHop && !transform(print)) print->hasFailed = true;
        print->hasFirstHop = true;
        memmove(print->sound, print->sound + hop, (block - hop) * sizeof(float));
        print->filled = 0;
    }
    return !print->hasFailed;
}

static int compare(const void *a, const void *b) {
    uint64_t x = *(const uint64_t *)a, y = *(const uint64_t *)b;
    return (x > y) - (x < y);
}

/// Sorts them; each is written once.
static uint8_t *pack(Points *points, int thinning, size_t *bytes) {
    // What doesn't fit the format goes.
    size_t fit = 0;
    for (size_t i = 0; i < points->count; i++) {
        if ((points->all[i] & OLAF_PRINT_TIME_MASK) < TIMES) points->all[fit++] = points->all[i];
    }
    points->count = fit;
    if (!points->count) return NULL;
    qsort(points->all, points->count, sizeof *points->all, compare);
    // The difference of two 34-bit keys takes at most 5 bytes.
    uint8_t *print = malloc(HEAD + points->count * 7);
    if (!print) return NULL;
    size_t at = HEAD;
    uint32_t count = 0;
    uint64_t last = 0;
    for (size_t i = 0; i < points->count; i++) {
        uint64_t point = points->all[i], more = (point >> OLAF_PRINT_TIME_BITS) - last;
        if (i && point == points->all[i - 1]) continue;
        last = point >> OLAF_PRINT_TIME_BITS;
        do {
            print[at++] = (uint8_t)((more & 127) | (more > 127 ? 128 : 0));
            more >>= 7;
        } while (more);
        print[at++] = (uint8_t)point;
        print[at++] = (uint8_t)(point >> 8);
        count++;
    }
    memcpy(print, "OLF\1", 4);
    print[4] = (uint8_t)thinning;
    print[5] = print[6] = print[7] = 0;
    for (int i = 0; i < 4; i++) print[8 + i] = (uint8_t)(count >> 8 * i);
    *bytes = at;
    return print;
}

uint8_t *olaf_print_finish(Olaf_Print *print, size_t *bytes) {
    size_t block = (size_t)print->config->audioBlockSize, hop = (size_t)print->config->audioStepSize;
    if (print->hasFirstHop && !print->hasFailed) {
        // What is left of the last hop, the rest of it silent.
        memset(print->sound + block - hop + print->filled, 0, (hop - print->filled) * sizeof(float));
        print->input.closed = true;
        transform(print);
    }
    print->hasFailed = true;
    return pack(&print->points, print->thinning, bytes);
}

const uint64_t *olaf_print_points(const Olaf_Print *print, size_t *count) {
    *count = print->points.count;
    return print->points.all;
}

uint8_t *olaf_print_cut(const Olaf_Print *print, double from, double seconds, int thinning, size_t *bytes) {
    const double step = 128.0 / OLAF_PRINT_RATE;
    Points points = { 0 };
    uint8_t *part = NULL;
    if (thinning < print->thinning || thinning > 255 || !isfinite(from) || !isfinite(seconds)) return NULL;
    for (size_t i = 0; i < print->points.count; i++) {
        uint64_t point = print->points.all[i], key = point >> OLAF_PRINT_TIME_BITS;
        double time = round((double)(point & OLAF_PRINT_TIME_MASK) - from / step);
        if (time < 0 || time * step >= seconds || !olaf_print_keeps(key, thinning)) continue;
        if (!add(&points, key << OLAF_PRINT_TIME_BITS | (uint64_t)time)) goto done;
    }
    part = pack(&points, thinning, bytes);
done:
    free(points.all);
    return part;
}

uint8_t *olaf_print_join(const Olaf_Print_Part *parts, size_t count, double seconds, size_t *bytes) {
    const double step = 128.0 / OLAF_PRINT_RATE;
    Points points = { 0 };
    uint8_t *whole = NULL;
    for (size_t i = 0; i < count; i++) {
        const uint8_t *print = parts[i].print, *end = print + parts[i].bytes;
        if (parts[i].bytes < HEAD || memcmp(print, "OLF\1", 4) || print[4] != parts[0].print[4] || !isfinite(parts[i].start)) goto done;
        uint32_t left = 0;
        for (int k = 0; k < 4; k++) left |= (uint32_t)print[8 + k] << 8 * k;
        uint64_t key = 0;
        for (print += HEAD; left; left--) {
            uint64_t more = 0;
            bool goes = true;
            for (int shift = 0; goes && print < end && shift < 35; shift += 7) {
                more |= (uint64_t)(*print & 127) << shift;
                goes = *print++ & 128;
            }
            key += more;
            if (goes || end - print < 2 || key >> 34) goto done;
            double time = round((print[0] | print[1] << 8) + parts[i].start / step);
            print += 2;
            if (time < 0 || time * step >= seconds || time >= TIMES) continue;
            if (!add(&points, key << OLAF_PRINT_TIME_BITS | (uint64_t)time)) goto done;
        }
        if (print != end) goto done;
    }
    if (count) whole = pack(&points, parts[0].print[4], bytes);
done:
    free(points.all);
    return whole;
}
