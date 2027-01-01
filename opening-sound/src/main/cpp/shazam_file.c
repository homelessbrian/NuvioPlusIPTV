// SPDX-License-Identifier: GPL-3.0-or-later
#include "shazam_file.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

enum {
    FRONT = 12,
    HEAD = 48,
    BANDS = 4,
    BAND = 0x60030040,
    /// A step's number is later there than its middle is.
    DELAY = 7,
    /// Of the pitches in sound_print.h: where they begin in 64ths of a bin, how many of those a quarter is, and how many quarters there are.
    LOWEST = 32 * 64,
    QUARTER = 16,
    PITCHES = 672 * 4,
    /// When it isn't known. ShazamKit finds much less then.
    LOUD = 24000,
    LONGEST = 1 << 24,
};

/// Where each band ends, in 64ths of a bin of 7.8125 Hz: at 520, 1450, 3500 and 5500 Hz.
static const uint16_t ENDS[BANDS] = { 4260, 11878, 28672, 45056 };

static uint32_t get(const uint8_t *at) { return at[0] | (uint32_t)at[1] << 8 | (uint32_t)at[2] << 16 | (uint32_t)at[3] << 24; }

static void put(uint8_t *at, uint32_t word, int bytes) {
    for (int i = 0; i < bytes; i++) at[i] = (uint8_t)(word >> 8 * i);
}

static uint32_t checksum(const uint8_t *at, size_t count) {
    uint32_t sum = ~0u;
    while (count--) {
        sum ^= *at++;
        for (int i = 0; i < 8; i++) sum = sum >> 1 ^ (0xedb88320 & -(sum & 1));
    }
    return ~sum;
}

static int by_time(const void *a, const void *b) {
    const Sound_Point *x = a, *y = b;
    return x->time != y->time ? (x->time > y->time) - (x->time < y->time) : (x->pitch > y->pitch) - (x->pitch < y->pitch);
}

Sound_Point *shazam_file_read(const uint8_t *file, size_t bytes, size_t *count) {
    if (bytes < FRONT + HEAD + 8 || get(file) != 0x25802580 || get(file + FRONT) != 0xcafe2580) return NULL;
    // Each point is five bytes.
    Sound_Point *points = malloc((bytes / 5) * sizeof *points);
    if (!points) return NULL;
    *count = 0;
    size_t at = FRONT + HEAD + 8;
    while (at + 8 <= bytes) {
        size_t length = get(file + at + 4), end = at + 8 + length;
        if (length > bytes - at - 8) goto wrong;
        int64_t time = 0;
        for (at += 8; at + 5 <= end; at += 5) {
            if (file[at] == 255) {
                time = get(file + at + 1);
                continue;
            }
            time += file[at];
            if (time > LONGEST) goto wrong;
            int pitch = ((file[at + 3] | file[at + 4] << 8) - LOWEST + QUARTER / 2) >> 4;
            if (pitch >= 0 && pitch < PITCHES && time >= DELAY) points[(*count)++] = (Sound_Point){ (int32_t)time - DELAY, (uint16_t)pitch, (uint16_t)(file[at + 1] | file[at + 2] << 8), true };
        }
        at = end + (-length & 3);
    }
    if (*count) {
        qsort(points, *count, sizeof *points, by_time);
        return points;
    }
wrong:
    free(points);
    return NULL;
}

uint8_t *shazam_file_write(const Sound_Point *points, size_t count, double seconds, size_t *bytes) {
    if (!count || !(seconds > 0 && seconds < 86400)) return NULL;
    // Ten bytes for a point after a long pause.
    uint8_t *file = calloc(1, FRONT + HEAD + 8 + BANDS * 12 + 10 * count);
    if (!file) return NULL;
    size_t at = FRONT + HEAD + 8;
    for (int band = 0; band < BANDS; band++) {
        size_t begin = at;
        int64_t last = 0;
        at += 8;
        for (size_t i = 0; i < count; i++) {
            uint32_t pitch = LOWEST + QUARTER * points[i].pitch;
            if (pitch >= ENDS[band] || (band && pitch < ENDS[band - 1])) continue;
            int64_t time = (int64_t)points[i].time + DELAY;
            if (time - last >= 255) {
                file[at] = 255;
                put(file + at + 1, (uint32_t)time, 4);
                at += 5;
                last = time;
            }
            file[at] = (uint8_t)(time - last);
            put(file + at + 1, points[i].loud ? points[i].loud : LOUD, 2);
            put(file + at + 3, pitch, 2);
            at += 5;
            last = time;
        }
        size_t length = at - begin - 8;
        if (!length) {
            at = begin;
            continue;
        }
        put(file + begin, BAND + (uint32_t)band, 4);
        put(file + begin + 4, (uint32_t)length, 4);
        at += -length & 3;
    }
    uint32_t size = (uint32_t)(at - FRONT - HEAD);
    put(file, 0x25802580, 4);
    put(file + 4, 2, 4);
    put(file + 8, FRONT, 4);
    uint8_t *head = file + FRONT;
    put(head, 0xcafe2580, 4);
    put(head + 8, size, 4);
    put(head + 12, 0x94119c00, 4);
    put(head + 28, 3u << 27, 4);
    put(head + 40, (uint32_t)(seconds * SOUND_PRINT_RATE) + 3840, 4);
    put(head + 44, (15u << 19) + 0x40000, 4);
    put(head + HEAD, 0x40000000, 4);
    put(head + HEAD + 4, size, 4);
    put(head + 4, checksum(head + 8, at - FRONT - 8), 4);
    *bytes = at;
    return file;
}
