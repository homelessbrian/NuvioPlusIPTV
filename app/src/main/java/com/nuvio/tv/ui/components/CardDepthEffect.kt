package com.nuvio.tv.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.CardDepthStyle
import com.nuvio.tv.domain.model.CardDepthSurface
import com.nuvio.tv.domain.model.DEFAULT_CARD_DEPTH_EDGE_COVERAGE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FocusZoomLevel(
    val storedKey: String,
    val label: String,
    val scale: Float,
    val castScale: Float,
    val shadowElevationDp: Int
) {
    SUBTLE("subtle", "Subtle", 1.045f, 1.055f, 10),
    MEDIUM("medium", "Medium", 1.075f, 1.085f, 14),
    BOLD("bold", "Bold", 1.11f, 1.12f, 18);

    companion object {
        fun fromStoredKey(key: String?): FocusZoomLevel =
            entries.firstOrNull { it.storedKey.equals(key, ignoreCase = true) } ?: MEDIUM
    }
}

const val APPLE_TV_FOCUS_SCALE = 1.075f
const val APPLE_TV_CAST_FOCUS_SCALE = 1.08f
const val APPLE_TV_SHADOW_ELEVATION_DP = 14

val LocalCardDepthStyle = staticCompositionLocalOf { CardDepthStyle() }
val LocalFocusZoomEnabled = staticCompositionLocalOf { true }
val LocalFocusZoomLevel = staticCompositionLocalOf { FocusZoomLevel.MEDIUM }
val LocalAmbientGlowEnabled = staticCompositionLocalOf { true }
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

object FocusZoomPrefs {
    private const val PREFS_NAME = "nuvio_focus_zoom_prefs"
    private const val KEY_ENABLED = "apple_tv_focus_zoom_enabled"
    private const val KEY_LEVEL = "focus_zoom_level"

    @Volatile
    private var loaded = false

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _level = MutableStateFlow(FocusZoomLevel.MEDIUM)
    val level: StateFlow<FocusZoomLevel> = _level.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
            _level.value = FocusZoomLevel.fromStoredKey(prefs.getString(KEY_LEVEL, null))
            loaded = true
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        _enabled.value = enabled
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun setLevel(context: Context, level: FocusZoomLevel) {
        _level.value = level
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LEVEL, level.storedKey)
            .apply()
    }
}

object AmbientGlowPrefs {
    private const val PREFS_NAME = "nuvio_visual_prefs"
    private const val KEY_ENABLED = "ambient_glow_enabled"

    @Volatile
    private var loaded = false

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
            loaded = true
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        _enabled.value = enabled
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}

object LiquidGlassPrefs {
    private const val PREFS_NAME = "nuvio_visual_prefs"
    private const val KEY_ENABLED = "liquid_glass_enabled"

    @Volatile
    private var loaded = false

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
            loaded = true
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        _enabled.value = enabled
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}

/**
 * Lightweight GPU-only Liquid Glass surface (zero RenderEffect blur so 1.8 GB Mali TVs stay at 60 FPS):
 * deep translucent obsidian fill, subtle top specular sheen, and crisp 1dp directional white hairline.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    enabled: Boolean,
    topAlpha: Float = 0.60f,
    bottomAlpha: Float = 0.72f,
    solidTopColor: Color = Color(0xFF101218),
    solidBottomColor: Color = Color(0xFF080A0E),
    drawBorder: Boolean = true
): Modifier {
    val bgBrush = if (enabled) {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF171D2B).copy(alpha = topAlpha),
                Color(0xFF0B0E16).copy(alpha = ((topAlpha + bottomAlpha) / 2f)),
                Color(0xFF07090F).copy(alpha = bottomAlpha)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                solidTopColor.copy(alpha = 0.90f),
                solidBottomColor.copy(alpha = 0.94f)
            )
        )
    }
    val base = background(bgBrush, shape)
    if (!enabled) return base
    val withSheen = base.drawWithCache {
        val sheenHeight = size.height * 0.24f
        val sheenBrush = if (sheenHeight > 0f) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.11f),
                    Color.White.copy(alpha = 0.03f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = sheenHeight
            )
        } else null
        val sheenSize = Size(size.width, sheenHeight)
        onDrawWithContent {
            drawContent()
            if (sheenBrush != null) {
                drawRect(brush = sheenBrush, size = sheenSize)
            }
        }
    }
    return if (drawBorder) {
        withSheen.border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.10f),
                    Color.White.copy(alpha = 0.05f)
                )
            ),
            shape = shape
        )
    } else {
        withSheen
    }
}

fun Modifier.nuvioCardDepth(
    shape: Shape,
    surface: CardDepthSurface,
    style: CardDepthStyle,
    fallbackBorderAlpha: Float = 0f
): Modifier {
    if (!style.isEnabledFor(surface)) {
        return if (fallbackBorderAlpha > 0f) {
            border(
                width = 1.dp,
                color = Color.White.copy(alpha = fallbackBorderAlpha),
                shape = shape
            )
        } else {
            this
        }
    }

    return cardDepthVisual(
        shape = shape,
        edgeStrength = style.edgeStrength.toFloat(),
        sheenStrength = style.sheenStrength.toFloat(),
        edgeCoverage = style.edgeCoverage.toFloat()
    )
}

fun Modifier.cardDepthVisual(
    shape: Shape,
    edgeStrength: Float,
    sheenStrength: Float,
    edgeCoverage: Float = DEFAULT_CARD_DEPTH_EDGE_COVERAGE.toFloat()
): Modifier {
    val edgeTop = edgeStrength.coerceIn(0f, 100f) / 100f
    val sheen = sheenStrength.coerceIn(0f, 100f) / 100f
    val coverage = edgeCoverage.coerceIn(0f, 100f) / 100f

    if (edgeTop <= 0f && sheen <= 0f) return this

    val withEdge = if (edgeTop > 0f) {
        border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = edgeTop),
                    Color.White.copy(alpha = edgeTop * (0.33f + 0.67f * coverage)),
                    Color.White.copy(alpha = edgeTop * coverage)
                )
            ),
            shape = shape
        )
    } else {
        this
    }

    return if (sheen > 0f) {
        withEdge.drawWithCache {
            val sheenHeight = size.height * 0.22f
            val sheenBrush = if (sheenHeight > 0f) {
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = sheen),
                        Color.Transparent
                    ),
                    startY = 0f,
                    endY = sheenHeight
                )
            } else null
            val sheenSize = Size(size.width, sheenHeight)
            onDrawWithContent {
                drawContent()
                if (sheenBrush != null) {
                    drawRect(brush = sheenBrush, size = sheenSize)
                }
            }
        }
    } else {
        withEdge
    }
}
