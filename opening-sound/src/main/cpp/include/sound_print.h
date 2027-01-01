// SPDX-License-Identifier: GPL-3.0-or-later
// The fingerprint of a sound: its loudest places, each by its time and its pitch.
//
// Format 1, little-endian: "NSP" and the number 1, the count of the words that follow (4 bytes), then 2 bytes for each point
// in the order of the time: how many steps of 8 ms after the one before (the upper 4 bits) and its pitch in quarters of
// 7.8125 Hz above 250 Hz (the lower 12). SOUND_PRINT_PAUSE is no point: 15 steps pass without one.
#ifndef SOUND_PRINT_H
#define SOUND_PRINT_H
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

enum {
    /// The rate the sound has to come in, in one channel.
    SOUND_PRINT_RATE = 16000,
    /// Samples in a step.
    SOUND_PRINT_STEP = 128,
    SOUND_PRINT_PAUSE = 0xffff,
};

typedef struct {
    /// In steps from the beginning.
    int32_t time;
    /// In quarters of 7.8125 Hz above 250 Hz.
    uint16_t pitch;
    /// 1477.3 more is e times the power, as in shazam_file.h. 0 when it isn't known.
    uint16_t loud;
    /// The loudest one far around as well. Only these are written; the rest helps to find them.
    bool isMain;
} Sound_Point;

typedef struct Sound_Print Sound_Print;

/// NULL when there is no memory for it.
Sound_Print *sound_print_new(void);
void sound_print_free(Sound_Print *print);
/// The next samples, however many. False when it can't go on; what it has is still good.
bool sound_print_hear(Sound_Print *print, const float *samples, size_t count);
/// The points told so far, in the order of the time. A point is told half a second after it was heard.
const Sound_Point *sound_print_points(const Sound_Print *print, size_t *count);
/// The fingerprint of `seconds` from `from` on, for the caller to free(). NULL when nothing is there.
uint8_t *sound_print_cut(const Sound_Print *print, double from, double seconds, size_t *bytes);
/// The same in the format of shazam_file.h.
uint8_t *sound_print_file(const Sound_Print *print, double from, double seconds, size_t *bytes);

typedef struct {
    const uint8_t *print;
    size_t bytes;
    /// Where it begins in the whole, in seconds. Below zero, its beginning is cut off.
    double start;
} Sound_Part;
/// One fingerprint of `seconds` out of parts, for the caller to free(). NULL when a part is no fingerprint or nothing is left.
uint8_t *sound_print_join(const Sound_Part *parts, size_t count, double seconds, size_t *bytes);

/// Reads a fingerprint, for the caller to free(). NULL when it is none.
Sound_Point *sound_print_read(const uint8_t *print, size_t bytes, size_t *count);

#ifdef __cplusplus
}
#endif
#endif
