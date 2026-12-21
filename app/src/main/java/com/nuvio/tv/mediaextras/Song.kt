/*
 * Adapted from BitChord by Kushagra Singh and contributors, via Nuvio One by zoga2o3-ops.
 * https://github.com/kushagrasinghx/BitChord
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/music/bitchord/data/model/Models.kt
 * 2026-12-16 ghbarker — retain the fields used by the personal library and require a source URI.
 * GNU General Public License v3. See LICENSE and MEDIA_CREDITS.md.
 */
package com.nuvio.tv.mediaextras

internal data class Song(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val durationText: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    val localUri: String
)
