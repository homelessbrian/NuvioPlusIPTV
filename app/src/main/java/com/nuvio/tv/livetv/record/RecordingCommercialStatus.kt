package com.nuvio.tv.livetv.record

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Where a finished recording's commercial check is up to, in a few words for its card and
 * Information: waiting, checking now, how many breaks, none, or couldn't check. Null when it
 * has never been checked (nothing to say).
 */
@Composable
internal fun commercialStatusLabel(rec: LiveTvRecording): String? {
    val scanning by RecordingCommercials.scanning.collectAsState()
    val progress by RecordingCommercials.scanProgress.collectAsState()
    val paused by RecordingCommercials.scanPaused.collectAsState()
    if (rec.status != RecordingStatus.DONE) return null
    // Checked before the count was kept: count the saved markers.
    val count = remember(rec.commercialBreakCount, rec.detectedCommercials, rec.durationSec) {
        if (rec.commercialBreakCount >= 0) rec.commercialBreakCount
        else rec.detectedCommercials?.let { RecordingCommercials.edl(it, (rec.durationSec * 1000).toLong()).size } ?: -1
    }
    return when {
        rec.commercialScanPending && !rec.fromOtherTv ->
            if (scanning == rec.id) {
                when (val stage = progress) {
                    CommercialScanProgress.RestartAfterLowMemory -> stringResource(R.string.iptv_dvr_status_memory_restart)
                    is CommercialScanProgress.LearningLogo -> if (paused) stringResource(R.string.iptv_dvr_status_logo_paused)
                        else stringResource(R.string.iptv_dvr_status_logo, stage.seconds / 60, stage.seconds % 60)
                    is CommercialScanProgress.Scanning -> stringResource(
                        if (paused) R.string.iptv_dvr_status_paused else R.string.iptv_dvr_status_checking_percent,
                        (stage.fraction * 100).toInt()
                    )
                }
            }
            else stringResource(R.string.iptv_dvr_status_waiting)
        rec.commercialScanFailed -> stringResource(R.string.iptv_dvr_status_failed)
        count > 0 -> stringResource(R.string.iptv_dvr_status_found, count)
        count == 0 -> stringResource(R.string.iptv_dvr_status_none)
        else -> null
    }
}

/** The status line on a recording's card, with a bar showing how far a check under way has got. */
@Composable
internal fun CommercialStatusLine(rec: LiveTvRecording) {
    val scanning by RecordingCommercials.scanning.collectAsState()
    val progress by RecordingCommercials.scanProgress.collectAsState()
    val label = commercialStatusLabel(rec) ?: return
    val colors = NuvioTheme.colors
    Column {
        LiveText(label, size = 12.sp, color = colors.TextTertiary, maxLines = 1)
        val stage = progress
        if (scanning == rec.id && rec.commercialScanPending && stage is CommercialScanProgress.Scanning) {
            ProgressLine(stage.fraction, colors.Secondary, Modifier.padding(top = 3.dp).width(160.dp))
        }
    }
}
