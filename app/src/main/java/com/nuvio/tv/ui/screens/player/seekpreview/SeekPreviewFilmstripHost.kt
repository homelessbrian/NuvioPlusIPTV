package com.nuvio.tv.ui.screens.player.seekpreview

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.thumbs.SeekThumbSettings
import com.nuvio.tv.livetv.thumbs.SeekThumbs
import com.nuvio.tv.livetv.thumbs.seekThumbMessageText
import com.nuvio.tv.livetv.thumbs.seekThumbTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates Seekr.tv (primary) with NuvioPlusIPTV's on-device SeekThumbs generator (automatic
 * fallback when Seekr has no key, returns 404/unavailable, or has no cached tile yet).
 */
internal object SeekPreviewCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _track = MutableStateFlow<SeekrTrack?>(null)
    val seekrTrack: StateFlow<SeekrTrack?> = _track.asStateFlow()

    private val _status = MutableStateFlow(SeekrLookupStatus.IDLE)
    val seekrStatus: StateFlow<SeekrLookupStatus> = _status.asStateFlow()

    @Volatile
    private var activeLookupKey: String? = null

    fun ensureLoaded(
        context: Context,
        contentId: String?,
        videoId: String?,
        contentType: String?,
        season: Int?,
        episode: Int?,
        durationMs: Long,
    ) {
        val apiKey = SeekrKeyPrefs.load(context)
        if (apiKey.isBlank()) {
            if (_status.value != SeekrLookupStatus.UNAVAILABLE) {
                clearTrack()
                _status.value = SeekrLookupStatus.UNAVAILABLE
            }
            return
        }
        val key = "$apiKey|${contentId.orEmpty()}|${videoId.orEmpty()}|${contentType.orEmpty()}|$season|$episode|${durationMs / 5_000L}"
        if (key == activeLookupKey && _status.value != SeekrLookupStatus.IDLE) return

        activeLookupKey = key
        clearTrack()
        _status.value = SeekrLookupStatus.LOADING
        scope.launch {
            val loaded = SeekrClient.loadTrack(
                apiKey = apiKey,
                contentId = contentId,
                videoId = videoId,
                contentType = contentType,
                season = season,
                episode = episode,
                durationMs = durationMs,
            )
            if (activeLookupKey != key) {
                loaded?.close()
                return@launch
            }
            if (loaded != null) {
                loaded.warmFirstSheets(2)
                _track.value = loaded
                _status.value = SeekrLookupStatus.READY
            } else {
                _status.value = SeekrLookupStatus.UNAVAILABLE
            }
        }
    }

    fun shouldGenerateOnDevice(): Boolean = _status.value != SeekrLookupStatus.READY

    fun close() {
        activeLookupKey = null
        clearTrack()
        _status.value = SeekrLookupStatus.IDLE
    }

    private fun clearTrack() {
        _track.value?.close()
        _track.value = null
    }
}

private const val FrameWidthFraction = 0.30f
private val MinFrameWidth = 240.dp
private val MaxFrameWidth = 400.dp
private val FrameGapAboveBar = 10.dp
private val MinCueTickSpacing = 5.dp
private const val MaxCueTicks = 400L

/**
 * Exact NuvioTV-Reshaped 5-frame scrub preview filmstrip above the progress bar.
 * Takes zero layout height so player controls never shift.
 *
 * Uses Seekr tiles when available and seamlessly falls back to NuvioPlusIPTV's on-device
 * [SeekThumbs] generator (generating previews while scrubbing/paused) whenever Seekr is missing.
 */
@Composable
internal fun SeekPreviewFilmstripAboveBar(
    owner: SeekThumbs.Owner,
    positionMs: Long,
    durationMs: Long,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val settings by SeekThumbSettings.values.collectAsState()
    if (!settings.enabled || durationMs <= 0L) return

    val seekrTrack by SeekPreviewCoordinator.seekrTrack.collectAsState()
    val seekrRevision by (seekrTrack?.revision ?: NoRev).collectAsState()
    val localVersion by SeekThumbs.version.collectAsState()
    val messages by SeekThumbs.messages.collectAsState()
    val context = LocalContext.current

    // Keep on-device generator steered to the scrubbed position when Seekr isn't answering it.
    LaunchedEffect(visible, positionMs, seekrTrack) {
        if (!visible) return@LaunchedEffect
        val track = seekrTrack
        if (track != null) {
            track.cueIndexAt(positionMs)?.let { track.warmAround(it) }
        } else {
            SeekThumbs.want(owner, positionMs)
        }
    }

    val slide = remember { Animatable(0f) }
    var previousStrip by remember(seekrTrack, owner) { mutableStateOf<Filmstrip?>(null) }

    val strip = remember(seekrTrack, seekrRevision, localVersion, positionMs, durationMs, owner) {
        val track = seekrTrack
        if (track != null) {
            val centerIdx = track.cueIndexAt(positionMs) ?: return@remember null
            val frames = List(FilmstripSize) { slot ->
                val idx = centerIdx + (slot - FilmstripSideFrames)
                val cue = track.cues.getOrNull(idx) ?: return@List null
                val scaledStart = (cue.startMs * track.scale).toLong()
                val bmp = track.cachedTileAtIndex(idx)
                FilmstripFrame(scaledStart, bmp)
            }
            Filmstrip(frames)
        } else {
            val step = SeekThumbs.intervalFor(durationMs).coerceAtLeast(10_000L)
            val centerCueMs = (positionMs / step) * step
            val frames = List(FilmstripSize) { slot ->
                val cueMs = centerCueMs + (slot - FilmstripSideFrames) * step
                if (cueMs < 0L || cueMs > durationMs) return@List null
                FilmstripFrame(cueMs, SeekThumbs.frame(owner, cueMs))
            }
            Filmstrip(frames)
        }
    }

    LaunchedEffect(strip?.center?.cueStartMs) {
        val currentCenter = strip?.center?.cueStartMs
        val prev = previousStrip
        if (currentCenter != null && prev != null) {
            val steps = prev.stepsTo(currentCenter)
            if (steps != null && steps != 0 && kotlin.math.abs(steps) <= FilmstripSideFrames) {
                slide.snapTo(steps.toFloat())
                slide.animateTo(0f, tween(durationMillis = 140))
            } else {
                slide.snapTo(0f)
            }
        }
        previousStrip = strip
    }

    val hasAnyFrame = strip?.frames?.any { it?.bitmap != null } == true
    val statusMsg = if (!hasAnyFrame && seekrTrack == null) {
        messages[owner]?.let { seekThumbMessageText(context, it) }
    } else {
        null
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, 0) {
                    placeable.placeRelative(0, -placeable.height)
                }
            }
    ) {
        AnimatedVisibility(
            visible = visible && (hasAnyFrame || statusMsg != null),
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(160))
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = FrameGapAboveBar)
            ) {
                val frameWidth = (maxWidth * FrameWidthFraction).coerceIn(MinFrameWidth, MaxFrameWidth)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (strip != null && hasAnyFrame) {
                        SeekPreviewFilmstripRow(
                            strip = strip,
                            slide = slide,
                            frameWidth = frameWidth
                        )
                    } else if (statusMsg != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xD90E1218))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = statusMsg,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC0E1218))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = seekThumbTime(positionMs),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

/** Subtle vertical cue ticks across the seek bar, matching NuvioTV-Reshaped. */
@Composable
internal fun SeekPreviewCueTicks(durationMs: Long, modifier: Modifier) {
    val seekrTrack by SeekPreviewCoordinator.seekrTrack.collectAsState()
    val intervalMs = seekrTrack?.let { (it.cueIntervalMs * it.scale).toLong() }
        ?: SeekThumbs.intervalFor(durationMs)
    if (intervalMs <= 0L || durationMs <= 0L) return
    val tickCount = durationMs / intervalMs
    if (tickCount !in 2..MaxCueTicks) return
    Canvas(modifier = modifier) {
        val stepPx = size.width * (intervalMs.toFloat() / durationMs.toFloat())
        if (stepPx < MinCueTickSpacing.toPx()) return@Canvas
        var x = stepPx
        while (x < size.width) {
            drawLine(
                color = Color.White.copy(alpha = 0.28f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx()
            )
            x += stepPx
        }
    }
}

private val NoRev: StateFlow<Int> = MutableStateFlow(0)
