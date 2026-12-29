package com.nuvio.tv.ui.components

import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Date
import kotlin.math.roundToInt

/** Persists the floating top bar toggles (both enabled by default in this personal fork). */
internal object LegacyTopBarPrefs {
    private const val PREFS_NAME = "nuvio_tv_legacy_topbar"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_MATCH_THEME = "match_theme"

    @Volatile private var prefs: SharedPreferences? = null
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _matchTheme = MutableStateFlow(true)
    val matchTheme: StateFlow<Boolean> = _matchTheme.asStateFlow()

    private val _restoreContentFocusNonce = MutableStateFlow(0)
    val restoreContentFocusNonce: StateFlow<Int> = _restoreContentFocusNonce.asStateFlow()

    fun requestRestoreContentFocus() {
        _restoreContentFocusNonce.value += 1
    }

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = sp.getBoolean(KEY_ENABLED, true)
            _matchTheme.value = sp.getBoolean(KEY_MATCH_THEME, true)
            prefs = sp
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        _enabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
    }

    fun setMatchTheme(context: Context, matchTheme: Boolean) {
        ensureLoaded(context)
        _matchTheme.value = matchTheme
        prefs?.edit()?.putBoolean(KEY_MATCH_THEME, matchTheme)?.apply()
    }
}

// Nuvio Echo frosted floating top bar proportions (scaled to 960x540dp TV viewport).
private val BarHeight = 40.dp
private val CapsuleHeight = 32.dp
private val TrackInset = 4.dp
private val PillGap = 3.dp
private val PillHorizontalPad = 13.dp

/**
 * Nuvio Echo-styled frosted floating top bar:
 * - Left: standalone circular profile avatar chip
 * - Center: airy translucent glass pill track with crisp hairline border (no right clock island)
 * - Search & Settings render as compact icon-only square pills, honoring exact sort order from Settings -> Menu -> Pages
 * - Selected capsule has frosted fill + thin hairline border; focused capsule uses high-contrast fill
 * - Theme-aware when LegacyTopBarPrefs.matchTheme is enabled.
 * - Consumes BOTH KeyDown and KeyUp on OK/Enter so no stray KeyUp ever clicks content underneath!
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun LegacyTopBarNavigation(
    visible: Boolean,
    drawerItems: List<DrawerItem>,
    selectedRoute: String?,
    activeProfileName: String,
    activeProfileColorHex: String,
    activeProfileAvatarImageUrl: String?,
    showProfileSelector: Boolean,
    barFocusRequester: FocusRequester,
    onSwitchProfile: () -> Unit,
    onSelectRoute: (String) -> Unit,
    onFocusDownToContent: () -> Unit,
    onFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    LaunchedEffect(Unit) { LegacyTopBarPrefs.ensureLoaded(context) }
    val matchTheme by LegacyTopBarPrefs.matchTheme.collectAsState()
    val liquidGlass = LocalLiquidGlassEnabled.current

    val themeColors = NuvioTheme.colors
    val glassSurface = if (matchTheme) {
        themeColors.Panel.copy(alpha = if (liquidGlass) 0.50f else 0.72f)
    } else {
        Color(0xFF1A1E2A).copy(alpha = if (liquidGlass) 0.48f else 0.76f)
    }
    val glassBorder = if (matchTheme) {
        if (liquidGlass) Color.White.copy(alpha = 0.24f) else themeColors.FocusRing.copy(alpha = 0.34f)
    } else {
        Color.White.copy(alpha = if (liquidGlass) 0.32f else 0.24f)
    }
    val selectedCapsuleColor = if (matchTheme) {
        themeColors.Secondary.copy(alpha = 0.28f)
    } else {
        Color.White.copy(alpha = 0.16f)
    }
    val selectedCapsuleBorder = if (matchTheme) {
        themeColors.FocusRing.copy(alpha = 0.62f)
    } else {
        Color.White.copy(alpha = 0.42f)
    }
    val focusedCapsuleColor = if (matchTheme) {
        themeColors.Secondary
    } else {
        Color.White
    }
    val focusedContentColor = if (focusedCapsuleColor.luminance() > 0.45f) {
        Color(0xFF0C0E14)
    } else {
        Color.White
    }

    // Respect the EXACT sort order configured in Settings -> Menu -> Pages (including Search & Settings!).
    val visibleTabs = remember(drawerItems) {
        drawerItems.filter { !it.isGroup }
    }

    var clockText by remember { mutableStateOf(formatClock(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatClock(context)
            delay(15_000L)
        }
    }

    var focusedRoute by remember { mutableStateOf<String?>(null) }
    var profileFocused by remember { mutableStateOf(false) }
    var pressingProfile by remember { mutableStateOf(false) }
    var pressingRoute by remember { mutableStateOf<String?>(null) }
    val hasBarFocus = profileFocused || focusedRoute != null
    LaunchedEffect(hasBarFocus) { onFocusChanged(hasBarFocus) }

    LaunchedEffect(visible) {
        if (!visible) {
            focusedRoute = null
            profileFocused = false
            pressingProfile = false
            pressingRoute = null
        }
    }

    val pillMetrics = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    val tabFocusRequesters = remember(visibleTabs) {
        visibleTabs.associate { it.route to FocusRequester() }
    }
    val profileFocusRequester = remember { FocusRequester() }

    val selectedMetric = selectedRoute?.let { pillMetrics[it] }
    val focusedMetric = focusedRoute?.let { pillMetrics[it] }

    val selX by animateFloatAsState(
        targetValue = selectedMetric?.first ?: 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 240f),
        label = "topBarSelX",
    )
    val selW by animateFloatAsState(
        targetValue = selectedMetric?.second ?: 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 240f),
        label = "topBarSelW",
    )
    val selA by animateFloatAsState(
        targetValue = if (selectedMetric != null) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 300f),
        label = "topBarSelA",
    )

    val focX by animateFloatAsState(
        targetValue = focusedMetric?.first ?: selX,
        animationSpec = spring(dampingRatio = 1f, stiffness = 240f),
        label = "topBarFocX",
    )
    val focW by animateFloatAsState(
        targetValue = focusedMetric?.second ?: selW,
        animationSpec = spring(dampingRatio = 1f, stiffness = 240f),
        label = "topBarFocW",
    )
    val focA by animateFloatAsState(
        targetValue = if (focusedMetric != null) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 300f),
        label = "topBarFocA",
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(170)) + slideInVertically(tween(200)) { -it },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(170)) { -it },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 14.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(BarHeight),
        ) {
            // LEFT: Standalone circular profile avatar chip
            if (activeProfileName.isNotEmpty() || !activeProfileAvatarImageUrl.isNullOrBlank()) {
                val avatarColor = remember(activeProfileColorHex) {
                    runCatching { Color(android.graphics.Color.parseColor(activeProfileColorHex)) }
                        .getOrDefault(Color(0xFF1E88E5))
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(BarHeight)
                        .focusRequester(profileFocusRequester)
                        .onFocusChanged { profileFocused = it.isFocused }
                        .onPreviewKeyEvent { ev ->
                            val isConfirm = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                            if (isConfirm) {
                                if (ev.type == KeyEventType.KeyDown) {
                                    pressingProfile = true
                                } else if (ev.type == KeyEventType.KeyUp && pressingProfile) {
                                    pressingProfile = false
                                    if (showProfileSelector) onSwitchProfile()
                                }
                                return@onPreviewKeyEvent true
                            }
                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (ev.key) {
                                Key.DirectionRight -> {
                                    visibleTabs.firstOrNull()?.let { tabFocusRequesters[it.route]?.requestFocus() }
                                    true
                                }
                                Key.DirectionDown -> {
                                    onFocusDownToContent()
                                    true
                                }
                                else -> false
                            }
                        }
                        .focusable()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { if (showProfileSelector) onSwitchProfile() }
                        .clip(CircleShape)
                        .background(if (profileFocused) focusedCapsuleColor else glassSurface)
                        .border(
                            width = if (profileFocused) 2.dp else 1.dp,
                            color = if (profileFocused) focusedCapsuleColor else glassBorder,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!activeProfileAvatarImageUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = activeProfileAvatarImageUrl,
                            contentDescription = activeProfileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(BarHeight - 6.dp)
                                .clip(CircleShape),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(BarHeight - 6.dp)
                                .clip(CircleShape)
                                .background(avatarColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = activeProfileName.take(1).uppercase(),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // CENTER: Floating frosted glass pill track with sliding selection & focus capsules
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .height(BarHeight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(glassSurface)
                    .border(BorderStroke(1.dp, glassBorder), RoundedCornerShape(999.dp))
                    .padding(horizontal = TrackInset + 2.dp, vertical = TrackInset),
            ) {
                if (selA > 0.02f && selW > 1f) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(selX.roundToInt(), 0) }
                            .width(with(density) { selW.toDp() })
                            .height(CapsuleHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .background(selectedCapsuleColor.copy(alpha = selectedCapsuleColor.alpha * selA))
                            .border(
                                BorderStroke(1.dp, selectedCapsuleBorder.copy(alpha = selectedCapsuleBorder.alpha * selA)),
                                RoundedCornerShape(999.dp),
                            ),
                    )
                }
                if (focA > 0.02f && focW > 1f) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(focX.roundToInt(), 0) }
                            .width(with(density) { focW.toDp() })
                            .height(CapsuleHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .background(focusedCapsuleColor.copy(alpha = focA)),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(PillGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    visibleTabs.forEachIndexed { index, item ->
                        val isSearch = item.route == Screen.Search.route
                        val isSettings = item.route == Screen.Settings.route
                        val isIconOnly = isSearch || isSettings
                        val isSelected = item.route == selectedRoute
                        val isFocused = item.route == focusedRoute
                        val requester = tabFocusRequesters[item.route] ?: FocusRequester()
                        val isDefaultTarget = item.route == selectedRoute ||
                            (selectedRoute == null && index == 0)
                        val tint = when {
                            isFocused -> focusedContentColor
                            isSelected -> Color.White
                            else -> Color.White.copy(alpha = 0.80f)
                        }

                        Box(
                            modifier = Modifier
                                .height(CapsuleHeight)
                                .then(if (isIconOnly) Modifier.width(CapsuleHeight) else Modifier)
                                .onGloballyPositioned { coords ->
                                    val x = coords.positionInParent().x
                                    val w = coords.size.width.toFloat()
                                    if (pillMetrics[item.route] != (x to w)) {
                                        pillMetrics[item.route] = x to w
                                    }
                                }
                                .then(if (isDefaultTarget) Modifier.focusRequester(barFocusRequester) else Modifier)
                                .focusRequester(requester)
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        focusedRoute = item.route
                                    } else if (focusedRoute == item.route) {
                                        focusedRoute = null
                                    }
                                }
                                .onPreviewKeyEvent { ev ->
                                    val isConfirm = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                                    if (isConfirm) {
                                        // Act on KeyUp and consume BOTH KeyDown & KeyUp so the button release
                                        // can never bleed through to a movie/show card on Home!
                                        if (ev.type == KeyEventType.KeyDown) {
                                            pressingRoute = item.route
                                        } else if (ev.type == KeyEventType.KeyUp && pressingRoute == item.route) {
                                            pressingRoute = null
                                            onSelectRoute(item.route)
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        Key.DirectionLeft -> {
                                            if (index > 0) {
                                                tabFocusRequesters[visibleTabs[index - 1].route]?.requestFocus()
                                            } else if (activeProfileName.isNotEmpty() || !activeProfileAvatarImageUrl.isNullOrBlank()) {
                                                profileFocusRequester.requestFocus()
                                            }
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            if (index < visibleTabs.lastIndex) {
                                                tabFocusRequesters[visibleTabs[index + 1].route]?.requestFocus()
                                            }
                                            true
                                        }
                                        Key.DirectionDown -> {
                                            onFocusDownToContent()
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                .focusable()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    onSelectRoute(item.route)
                                }
                                .padding(horizontal = if (isIconOnly) 0.dp else PillHorizontalPad),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isSearch -> Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = item.label,
                                    tint = tint,
                                    modifier = Modifier.size(16.dp),
                                )
                                isSettings -> Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = item.label,
                                    tint = tint,
                                    modifier = Modifier.size(16.dp),
                                )
                                else -> Text(
                                    text = item.label,
                                    color = tint,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // RIGHT: Matching frosted clock island sharing the exact same vertical center line
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .height(BarHeight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(glassSurface)
                    .border(BorderStroke(1.dp, glassBorder), RoundedCornerShape(999.dp))
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = clockText,
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private fun formatClock(context: Context): String =
    DateFormat.getTimeFormat(context).format(Date())
