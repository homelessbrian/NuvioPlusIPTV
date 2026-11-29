package com.nuvio.tv.livetv.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/**
 * Where a finished recording's commercial check is up to, in a few words for its card and
 * Information: waiting, checking now, how many breaks, none, or couldn't check. Null when it
 * has never been checked (nothing to say).
 */
@Composable
internal fun commercialStatusLabel(rec: LiveTvRecording): String? {
    val scanning by RecordingCommercials.scanning.collectAsState()
    if (rec.status != RecordingStatus.DONE) return null
    // Checked before the count was kept: count the saved markers.
    val count = remember(rec.commercialBreakCount, rec.detectedCommercials, rec.durationSec) {
        if (rec.commercialBreakCount >= 0) rec.commercialBreakCount
        else rec.detectedCommercials?.let { RecordingCommercials.edl(it, (rec.durationSec * 1000).toLong()).size } ?: -1
    }
    return when {
        rec.commercialScanPending && !rec.fromOtherTv ->
            if (scanning == rec.id) stringResource(R.string.iptv_dvr_status_checking)
            else stringResource(R.string.iptv_dvr_status_waiting)
        rec.commercialScanFailed -> stringResource(R.string.iptv_dvr_status_failed)
        count > 0 -> stringResource(R.string.iptv_dvr_status_found, count)
        count == 0 -> stringResource(R.string.iptv_dvr_status_none)
        else -> null
    }
}
