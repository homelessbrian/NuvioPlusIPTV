// SPDX-License-Identifier: AGPL-3.0-or-later
// The fingerprint of a song, made with Olaf (https://github.com/JorenSix/Olaf) 4.1.2 and its default settings.
//
// Format 1, little-endian: "OLF" and the number 1, the thinning (1 byte: only keys that olaf_print_keeps() are in it),
// 3 zero bytes and the count (4 bytes). Then for each point, in the order of the keys: how much its key is above the one
// before (7 bits a byte, the lowest first, the top bit says that more follow) and its time (2 bytes, in steps of 8 ms).
#ifndef OLAF_PRINT_H
#define OLAF_PRINT_H
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

/// The rate the sound has to come in, in one channel.
enum { OLAF_PRINT_RATE = 16000 };

typedef struct Olaf_Print Olaf_Print;

/// `thinning` 2 keeps about every second point. NULL when there is no memory for it.
Olaf_Print *olaf_print_new(int thinning);
/// The next samples, however many. False when it can't go on; what it has is still good.
bool olaf_print_hear(Olaf_Print *print, const float *samples, size_t count);
/// The fingerprint of everything heard, for the caller to free(). NULL when there is none. Nothing more can be heard then.
uint8_t *olaf_print_finish(Olaf_Print *print, size_t *bytes);
void olaf_print_free(Olaf_Print *print);

/// The points so far, as they came: the key above, the time in steps of 8 ms below. The next olaf_print_hear() may move them.
#define OLAF_PRINT_TIME_BITS 30
#define OLAF_PRINT_TIME_MASK ((UINT64_C(1) << OLAF_PRINT_TIME_BITS) - 1)
const uint64_t *olaf_print_points(const Olaf_Print *print, size_t *count);
/// The fingerprint of `seconds` from `from` on, out of what was heard so far, for the caller to free(). NULL when nothing is there.
uint8_t *olaf_print_cut(const Olaf_Print *print, double from, double seconds, int thinning, size_t *bytes);

typedef struct {
    const uint8_t *print;
    size_t bytes;
    /// Where it begins in the whole, in seconds. Below zero, its beginning is cut off.
    double start;
} Olaf_Print_Part;
/// One fingerprint of `seconds` out of parts made with the same thinning, for the caller to free().
/// NULL when a part is no fingerprint or nothing is left.
uint8_t *olaf_print_join(const Olaf_Print_Part *parts, size_t count, double seconds, size_t *bytes);

/// Whether the points with this key stay: the same keys everywhere, whatever the sound.
bool olaf_print_keeps(uint64_t key, int thinning);

#ifdef __cplusplus
}
#endif
#endif
