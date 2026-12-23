package com.nuvio.tv.livetv.sports.probe

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.ChannelMatch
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
        SportsProbeStatus.QUEUED -> stringResource(R.string.iptv_sports_probe_waiting)
        SportsProbeStatus.CHECKING -> stringResource(R.string.iptv_sports_probe_checking)
        SportsProbeStatus.WORKING -> if (result?.playbackVerified == true) stringResource(R.string.iptv_sports_probe_playing) else stringResource(R.string.iptv_sports_probe_working)
        SportsProbeStatus.UNAVAILABLE -> stringResource(R.string.iptv_sports_probe_unavailable)
        SportsProbeStatus.UNVERIFIED -> stringResource(R.string.iptv_sports_probe_unverified)
        SportsProbeStatus.PROTECTED -> stringResource(R.string.iptv_sports_probe_protected)
        SportsProbeStatus.DEFERRED -> stringResource(R.string.iptv_sports_probe_on_hold).takeUnless { result.waitingForAccount }
        null -> stringResource(R.string.iptv_sports_probe_not_checked)
    }
    val unknownSize = stringResource(R.string.iptv_sports_probe_size_unknown).takeIf { result?.status == SportsProbeStatus.WORKING && result.height <= 0 }
    val check = result?.takeUnless { it.playbackVerified }
    val detail = check?.detail?.takeIf(String::isNotBlank)?.let { probeDetailText(it) }
    val age = check?.checkedAtMs?.takeIf { it > 0 }?.let {
        val seconds = (now - it).coerceAtLeast(0) / 1_000
        when {
            seconds < 60 -> null
            seconds < 3_600 -> stringResource(R.string.iptv_sports_probe_age_minutes, seconds / 60)
            else -> stringResource(R.string.iptv_sports_probe_age_hours, seconds / 3_600)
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

/**
 * Probe result details are made as English sentinels where they are produced — some are
 * compared in the queue (e.g. "Timed out" drives the recheck decision) and asserted by tests
 * (e.g. "Provider rate limited (HTTP 429)") — so they are only translated here, where they
 * are shown. Anything not in the map (e.g. "HTTP 404", or a detail already resolved from a
 * resource at creation) is shown as-is.
 */
@Composable
internal fun probeDetailText(detail: String): String = when (detail) {
    "No video track" -> stringResource(R.string.iptv_sports_probe_detail_no_video_track)
    "Too little video" -> stringResource(R.string.iptv_sports_probe_detail_too_little_video)
    "Check limit reached" -> stringResource(R.string.iptv_sports_probe_detail_check_limit)
    "Provider rate limited (HTTP 429)" -> stringResource(R.string.iptv_sports_probe_detail_rate_limited_429)
    "Provider rate limited" -> stringResource(R.string.iptv_sports_probe_detail_rate_limited)
    SPORTS_PROBE_UNKNOWN_FORMAT -> stringResource(R.string.iptv_sports_probe_detail_unknown_format)
    SPORTS_PROBE_TIMED_OUT -> stringResource(R.string.iptv_sports_probe_detail_timed_out)
    "VPN or provider" -> stringResource(R.string.iptv_sports_probe_detail_vpn_or_provider)
    "Channel is no longer available" -> stringResource(R.string.iptv_sports_probe_detail_channel_unavailable)
    "Check cancelled" -> stringResource(R.string.iptv_sports_probe_detail_check_cancelled)
    "Channel changed; check again" -> stringResource(R.string.iptv_sports_probe_detail_channel_changed)
    "Video playing" -> stringResource(R.string.iptv_sports_probe_detail_video_playing)
    "Video info pending" -> stringResource(R.string.iptv_sports_probe_detail_video_info_pending)
    "Used backup" -> stringResource(R.string.iptv_sports_probe_detail_used_backup)
    SPORTS_PROBE_ACCOUNT_WAITING -> stringResource(R.string.iptv_sports_probe_detail_waiting_connection)
    SPORTS_PROBE_ACCOUNT_BUSY -> stringResource(R.string.iptv_sports_probe_detail_busy)
    else -> detail
}

@Composable
internal fun checkSummary(results: List<SportsProbeResult?>, now: Long): Pair<String, Color>? {
    val done = results.filterNotNull()
    if (done.isEmpty()) return null
    val busy = done.any { it.status == SportsProbeStatus.QUEUED || it.status == SportsProbeStatus.CHECKING }
    val working = done.count { it.status == SportsProbeStatus.WORKING }
    // Only a channel that was checked and found broken counts against the list. One the check
    // couldn't finish (timed out, protected, waiting) is "not checked", not "not working".
    val broken = done.count { it.status == SportsProbeStatus.UNAVAILABLE }
    if (busy && working + broken == 0) return stringResource(R.string.iptv_sports_probe_checking_channels) to SportsLook.Dim
    val total = results.size
    val notChecked = total - working - broken -
        done.count { it.status == SportsProbeStatus.QUEUED || it.status == SportsProbeStatus.CHECKING }
    val count = when {
        working == total -> if (total == 1) stringResource(R.string.iptv_sports_probe_working) else stringResource(R.string.iptv_sports_probe_all_working, total)
        working + broken == 0 -> null
        broken == 0 -> stringResource(R.string.iptv_sports_probe_n_working, working)
        else -> stringResource(R.string.iptv_sports_probe_n_of_m_working, working, working + broken)
    }
    val unchecked = if (!busy && notChecked > 0) stringResource(R.string.iptv_sports_probe_n_not_checked, notChecked) else null
    val newest = done.maxOf { it.checkedAtMs }
    val seconds = if (newest > 0) (now - newest).coerceAtLeast(0) / 1_000 else -1
    val age = when {
        busy -> stringResource(R.string.iptv_sports_probe_checking_lower)
        seconds < 0 -> null
        seconds < 60 -> stringResource(R.string.iptv_sports_probe_checked_just_now)
        seconds < 3_600 -> stringResource(R.string.iptv_sports_probe_checked_m_ago, seconds / 60)
        else -> stringResource(R.string.iptv_sports_probe_checked_h_ago, seconds / 3_600)
    }
    val color = when {
        broken > 0 -> Color(0xFFF0C36A)
        working == total -> Color(0xFF5FD38D)
        else -> SportsLook.Dim
    }
    val parts = listOfNotNull(count, unchecked, age)
    return if (count == null && unchecked == null) null else parts.joinToString(" · ") to color
}

/** Only compare picture quality within the healthiest tier. A backup switch is still
 * evidence of failure when the user has turned automatic checks off. */
internal fun bestChannelKey(
    rows: List<ChannelMatch>,
    checks: Map<String, SportsProbeResult>,
    showChecks: Boolean = true,
): String? {
    if (rows.size < 2) return null
    val active = checks.takeIf { showChecks }
    val certain = rows.any { !it.doubtful }
    val eligible = rows.filterNot {
        val key = it.channel.key
        (certain && it.doubtful) || checks[key]?.failedOver == true || active?.get(key)?.status == SportsProbeStatus.UNAVAILABLE
    }
    val health = eligible.minOfOrNull { probeHealthRank(active?.get(it.channel.key)) } ?: return null
    val ranked = eligible.mapNotNull { match ->
        val key = match.channel.key
        val check = active?.get(key)
        if (probeHealthRank(check) != health) return@mapNotNull null
        sportsRowQuality(match, check)?.let { key to it }
    }
    val best = ranked.minWithOrNull(compareBy(sportsQualityOrder) { it.second }) ?: return null
    // Do not add a badge if all the choices are equivalent.
    if (ranked.size == rows.size && ranked.all { sportsQualityOrder.compare(it.second, best.second) == 0 }) return null
    return best.first
}
