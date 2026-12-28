/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** YouTube keeps the last 12 hours of a live stream; a little less, so its oldest pieces are still there. */
private const val KEPT_US = (12 * 60 - 5) * 60_000_000L

/** Stands for the time the manifest is read, see [withClock]. */
private const val NOW = "NUVIO-NOW"

private val SETS = Regex("<AdaptationSet\\b.*?</AdaptationSet>", RegexOption.DOT_MATCHES_ALL)
private val TEMPLATE = Regex("<SegmentTemplate\\b.*?</SegmentTemplate>", RegexOption.DOT_MATCHES_ALL)
private val MEDIA = Regex("\\bmedia=\"([^\"]+)\"")
private val HEIGHT = Regex("\\bheight=\"(\\d+)\"")

/**
 * The engine's live manifest [mpd] in the form Media3 plays: with the time the stream began and no list of pieces, so the
 * player works out the newest one from the clock. It starts at live and goes back as far as YouTube keeps the stream.
 *
 * [number] is the newest piece when the links were looked up ([atMs], this device's clock) and [timeMs] its time on the
 * stream's own clock. [pieceSec] is how long YouTube says a piece is, 0 when it doesn't. Null when it can't be made.
 */
internal fun liveDashManifest(mpd: String, number: Int, timeMs: Long, atMs: Long, pieceSec: Int = 0): String? {
    if ("type=\"dynamic\"" !in mpd || number <= 0 || timeMs <= 0L) return null
    val said = pieceSec * 1_000_000L
    // A stream that stopped for a while, or whose clock didn't start at zero, gives a wrong average.
    val average = Math.round(timeMs * 1_000.0 / number)
    val piece = if (said > 0L && (average < said * 0.8 || average > said * 1.2)) said else average
    if (piece !in 500_000L..20_000_000L) return null
    val back = minOf(number.toLong(), KEPT_US / piece)
    val first = number - back
    val offset = (timeMs * 1_000L - back * piece).coerceAtLeast(0L)
    val delayMs = (piece * 3 / 1_000L).coerceAtLeast(10_000L)

    val sets = SETS.findAll(mpd).map { it.value }.filter { set -> TEMPLATE.find(set)?.let { MEDIA.containsMatchIn(it.value) } == true }.toList()
    fun kind(type: String) = sets.filter { "mimeType=\"$type" in it }
    fun height(of: List<String>) = of.flatMap { HEIGHT.findAll(it) }.maxOfOrNull { it.groupValues[1].toInt() } ?: 0
    // The H.264 ones where possible; the others only when they have a sharper picture.
    val mp4 = kind("video/mp4")
    val webm = kind("video/webm")
    val video = if (height(webm) > height(mp4)) mp4 + webm else mp4
    val audio = kind("audio/mp4").ifEmpty { kind("audio/webm") }
    if (video.isEmpty() || audio.isEmpty()) return null

    val body = (video + audio).joinToString("\n") { set ->
        TEMPLATE.replace(set) { template ->
            val media = MEDIA.find(template.value)?.groupValues?.get(1).orEmpty()
            "<SegmentTemplate timescale=\"1000000\" duration=\"$piece\" startNumber=\"$first\" " +
                "presentationTimeOffset=\"$offset\" media=\"$media\"/>"
        }
    }
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
        "<MPD xmlns=\"urn:mpeg:DASH:schema:MPD:2011\" xmlns:yt=\"http://youtube.com/yt/2012/10/10\" type=\"dynamic\" " +
        "profiles=\"urn:mpeg:dash:profile:isoff-live:2011\" minBufferTime=\"PT1.500S\" " +
        "availabilityStartTime=\"${dashTime(atMs - back * piece / 1_000L)}\" " +
        "timeShiftBufferDepth=\"PT${KEPT_US / 1_000_000L}S\" " +
        "suggestedPresentationDelay=\"PT${delayMs / 1_000L}.${"%03d".format(Locale.ROOT, delayMs % 1_000L)}S\">\n" +
        "<UTCTiming schemeIdUri=\"urn:mpeg:dash:utc:direct:2014\" value=\"$NOW\"/>\n" +
        "<Period id=\"0\" start=\"PT0S\">\n$body\n</Period>\n</MPD>"
}

/** [mpd] as it is handed to the player: a live one says what time it is now by the clock it was made with, not the internet's. */
internal fun withClock(mpd: ByteArray, nowMs: Long = System.currentTimeMillis()): ByteArray {
    // Only near the start, and only ours: the others go through as they are.
    val start = String(mpd, 0, minOf(mpd.size, 1_024), Charsets.UTF_8)
    if (NOW !in start) return mpd
    return String(mpd, Charsets.UTF_8).replaceFirst(NOW, dashTime(nowMs)).toByteArray(Charsets.UTF_8)
}

private fun dashTime(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
