// SPDX-License-Identifier: GPL-3.0-or-later
// The points of a sound in the file format of ShazamKit's signatures, as the open source project SongRec describes it.
// Nuvio for Apple TV keeps the openings in it.
//
// Little-endian. 12 bytes in front, then a head of 48 bytes, and 4 bands of points: how many steps of 8 ms after the one
// before, how loud, and the pitch in 64ths of 7.8125 Hz.
#ifndef SHAZAM_FILE_H
#define SHAZAM_FILE_H
#include "sound_print.h"
#ifdef __cplusplus
extern "C" {
#endif

/// The points inside, in the order of the time, for the caller to free(). NULL when it isn't such a file.
Sound_Point *shazam_file_read(const uint8_t *file, size_t bytes, size_t *count);
/// A file of these points, of a sound this long, for the caller to free(). NULL when there is none.
uint8_t *shazam_file_write(const Sound_Point *points, size_t count, double seconds, size_t *bytes);

#ifdef __cplusplus
}
#endif
#endif
