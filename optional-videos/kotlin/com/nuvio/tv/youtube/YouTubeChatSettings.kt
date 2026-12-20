/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeChatSettings.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/** How the in-player live chat looks. Kept in [YouTubeSettings], applied as the viewer changes it. */
data class ChatAppearance(
    val position: String = "center_end",
    val size: String = "medium",
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val nameColor: Int = 0xFF9BB8FF.toInt(),
    val backgroundOpacity: Int = 60
)

private val POSITIONS = listOf(
    "top_start", "top_center", "top_end",
    "center_start", "center", "center_end",
    "bottom_start", "bottom_center", "bottom_end"
)
private val SIZES = listOf("small", "medium", "large")
private val COLORS = listOf(
    0xFFFFFFFF.toInt(),
    0xFFD0D0D0.toInt(),
    0xFFFFE066.toInt(),
    0xFF7FE3FF.toInt(),
    0xFF8CFF9E.toInt(),
    0xFFFF9B9B.toInt()
)
private val OPACITIES = listOf(0, 25, 50, 75, 90)

fun loadChatAppearance(context: Context) = ChatAppearance(
    position = YouTubeSettings.chatPosition(context),
    size = YouTubeSettings.chatSize(context),
    textColor = YouTubeSettings.chatTextColor(context),
    nameColor = YouTubeSettings.chatNameColor(context),
    backgroundOpacity = YouTubeSettings.chatBackgroundOpacity(context)
)

fun saveChatAppearance(appearance: ChatAppearance, context: Context) {
    YouTubeSettings.setChatPosition(context, appearance.position)
    YouTubeSettings.setChatSize(context, appearance.size)
    YouTubeSettings.setChatTextColor(context, appearance.textColor)
    YouTubeSettings.setChatNameColor(context, appearance.nameColor)
    YouTubeSettings.setChatBackgroundOpacity(context, appearance.backgroundOpacity)
}

@Composable
fun chatPositionLabel(value: String): String = when (value) {
    "top_start" -> stringResource(R.string.nutube_pos_top_left)
    "top_center" -> stringResource(R.string.nutube_pos_top_center)
    "top_end" -> stringResource(R.string.nutube_pos_top_right)
    "center_start" -> stringResource(R.string.nutube_pos_middle_left)
    "center" -> stringResource(R.string.nutube_pos_center)
    "center_end" -> stringResource(R.string.nutube_pos_middle_right)
    "bottom_start" -> stringResource(R.string.nutube_pos_bottom_left)
    "bottom_center" -> stringResource(R.string.nutube_pos_bottom_center)
    else -> stringResource(R.string.nutube_pos_bottom_right)
}

@Composable
fun chatSizeLabel(value: String): String = when (value) {
    "small" -> stringResource(R.string.nutube_size_small)
    "large" -> stringResource(R.string.nutube_size_large)
    else -> stringResource(R.string.nutube_size_medium)
}

@Composable
fun chatColorLabel(value: Int): String = when (value) {
    COLORS[0] -> stringResource(R.string.nutube_colour_white)
    COLORS[1] -> stringResource(R.string.nutube_colour_light_grey)
    COLORS[2] -> stringResource(R.string.nutube_colour_yellow)
    COLORS[3] -> stringResource(R.string.nutube_colour_cyan)
    COLORS[4] -> stringResource(R.string.nutube_colour_green)
    else -> stringResource(R.string.nutube_colour_red)
}

private fun nextPosition(value: String) = POSITIONS[(POSITIONS.indexOf(value).coerceAtLeast(0) + 1) % POSITIONS.size]
private fun nextSize(value: String) = SIZES[(SIZES.indexOf(value).coerceAtLeast(0) + 1) % SIZES.size]
private fun nextColor(value: Int) = COLORS[(COLORS.indexOf(value).coerceAtLeast(0) + 1) % COLORS.size]
private fun nextOpacity(value: Int) = OPACITIES[(OPACITIES.indexOf(value).coerceAtLeast(0) + 1) % OPACITIES.size]

/**
 * Chat appearance settings shown over the player, with the chat itself still visible so every
 * change is seen immediately. Each row cycles when pressed, which keeps it to one remote action.
 * Drawn as a Modern pop-up on the right (NuTubeSheet), so the chat stays in view beside it.
 */
@Composable
fun YouTubeChatSettingsPanel(
    appearance: ChatAppearance,
    onChange: (ChatAppearance) -> Unit,
    onClose: () -> Unit
) {
    NuTubeSheet(
        title = stringResource(R.string.nutube_live_chat),
        subtitle = stringResource(R.string.nutube_changes_now),
        onClose = onClose,
    ) { first ->
        NuTubeSheetRow(stringResource(R.string.nutube_position), chatPositionLabel(appearance.position), requester = first) {
            onChange(appearance.copy(position = nextPosition(appearance.position)))
        }
        NuTubeSheetRow(stringResource(R.string.nutube_size), chatSizeLabel(appearance.size)) {
            onChange(appearance.copy(size = nextSize(appearance.size)))
        }
        NuTubeSheetRow(stringResource(R.string.nutube_text_colour), chatColorLabel(appearance.textColor)) {
            onChange(appearance.copy(textColor = nextColor(appearance.textColor)))
        }
        NuTubeSheetRow(stringResource(R.string.nutube_name_colour), chatColorLabel(appearance.nameColor)) {
            onChange(appearance.copy(nameColor = nextColor(appearance.nameColor)))
        }
        NuTubeSheetRow(stringResource(R.string.nutube_background), "${appearance.backgroundOpacity}%") {
            onChange(appearance.copy(backgroundOpacity = nextOpacity(appearance.backgroundOpacity)))
        }
        NuTubeSheetRow(stringResource(R.string.nutube_done), onClick = onClose)
    }
}
