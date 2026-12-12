package com.nuvio.tv.livetv.sports.probe

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.sports.SportsLook
import com.nuvio.tv.livetv.ui.LiveText

/** Stream health remains separate from the guide's statement about the programme. */
@Composable
internal fun SportsProbeStatusLine(result: SportsProbeResult?, now: Long, modifier: Modifier = Modifier) {
    val color = when (result?.status) {
        SportsProbeStatus.WORKING -> Color(0xFF5FD38D)
        SportsProbeStatus.UNAVAILABLE -> Color(0xFFFF9B95)
        SportsProbeStatus.UNVERIFIED, SportsProbeStatus.PROTECTED -> Color(0xFFF0C36A)
        else -> SportsLook.Dim
    }
    val status = when (result?.status) {
        SportsProbeStatus.QUEUED -> "Waiting"
        SportsProbeStatus.CHECKING -> "Checking…"
        SportsProbeStatus.WORKING -> if (result?.playbackVerified == true) "Playing" else "Working"
        SportsProbeStatus.UNAVAILABLE -> "Unavailable"
        SportsProbeStatus.UNVERIFIED -> "Unverified"
        SportsProbeStatus.PROTECTED -> "Protected"
        SportsProbeStatus.DEFERRED -> "On hold".takeUnless { result.waitingForAccount }
        null -> "Not checked"
    }
    val unknownSize = "Size unknown".takeIf { result?.status == SportsProbeStatus.WORKING && result.height <= 0 }
    val check = result?.takeUnless { it.playbackVerified }
    val detail = check?.detail?.takeIf(String::isNotBlank)
    val age = check?.checkedAtMs?.takeIf { it > 0 }?.let {
        val seconds = (now - it).coerceAtLeast(0) / 1_000
        when {
            seconds < 60 -> null
            seconds < 3_600 -> "${seconds / 60}m ago"
            else -> "${seconds / 3_600}h ago"
        }
    }
    LiveText(
        listOfNotNull(status, unknownSize, detail, age).joinToString(" · "),
        modifier = modifier, color = color, size = 10.sp, weight = FontWeight.Medium, maxLines = 1,
    )
}

/**
 * One line for the whole channel list's stream check, above the rows: "Checking channels…" while it
 * runs, then "7 of 8 working · checked 2m ago" (green when all work, amber when some don't).
 * Null before anything has been checked.
 */
internal fun checkSummary(results: List<SportsProbeResult?>, now: Long): Pair<String, Color>? {
    val done = results.filterNotNull()
    if (done.isEmpty()) return null
    val busy = done.any { it.status == SportsProbeStatus.QUEUED || it.status == SportsProbeStatus.CHECKING }
    val working = done.count { it.status == SportsProbeStatus.WORKING }
    // Only a channel that was checked and found broken counts against the list. One the check
    // couldn't finish (timed out, protected, waiting) is "not checked", not "not working".
    val broken = done.count { it.status == SportsProbeStatus.UNAVAILABLE }
    if (busy && working + broken == 0) return "Checking channels…" to SportsLook.Dim
    val total = results.size
    val notChecked = total - working - broken -
        done.count { it.status == SportsProbeStatus.QUEUED || it.status == SportsProbeStatus.CHECKING }
    val count = when {
        working == total -> if (total == 1) "Working" else "All $total working"
        working + broken == 0 -> null
        broken == 0 -> "$working working"
        else -> "$working of ${working + broken} working"
    }
    val unchecked = if (!busy && notChecked > 0) "$notChecked not checked" else null
    val newest = done.maxOf { it.checkedAtMs }
    val seconds = if (newest > 0) (now - newest).coerceAtLeast(0) / 1_000 else -1
    val age = when {
        busy -> "checking…"
        seconds < 0 -> null
        seconds < 60 -> "checked just now"
        seconds < 3_600 -> "checked ${seconds / 60}m ago"
        else -> "checked ${seconds / 3_600}h ago"
    }
    val color = when {
        broken > 0 -> Color(0xFFF0C36A)
        working == total -> Color(0xFF5FD38D)
        else -> SportsLook.Dim
    }
    val parts = listOfNotNull(count, unchecked, age)
    return if (count == null && unchecked == null) null else parts.joinToString(" · ") to color
}

/**
 * The channel to tag BEST: of the ones not found broken, the biggest picture, then the smoothest.
 * Null when there's only one channel, nothing says its quality, or the top ones are all the same
 * (a BEST that doesn't pick anything out would only add noise).
 */
internal fun bestChannelKey(rows: List<com.nuvio.tv.livetv.sports.ChannelMatch>, checks: Map<String, SportsProbeResult>?): String? {
    if (rows.size < 2) return null
    val ranked = rows.mapNotNull { m ->
        val check = checks?.get(m.channel.key)
        if (check?.status == SportsProbeStatus.UNAVAILABLE) return@mapNotNull null
        val q = sportsRowQuality(m, check) ?: return@mapNotNull null
        q.rank.takeIf { it > 0 }?.let { m.channel.key to it }
    }
    val top = ranked.maxOfOrNull { it.second } ?: return null
    if (ranked.size == rows.size && ranked.all { it.second == top }) return null
    return ranked.first { it.second == top }.first
}
