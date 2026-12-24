package com.nuvio.tv.livetv.sports

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/** A match reason in the current language, for showing on screen. */
@Composable
fun MatchReason.text(): String = when (this) {
    is MatchReason.Guide -> stringResource(R.string.iptv_sports_match_guide, title)
    MatchReason.ChannelName -> stringResource(R.string.iptv_sports_match_channel_name)
    is MatchReason.ListedByEspn -> stringResource(R.string.iptv_sports_match_listed_by_espn, network)
    is MatchReason.YourChannel -> stringResource(R.string.iptv_sports_match_your_channel, label)
    MatchReason.YourPick -> stringResource(R.string.iptv_sports_match_your_pick)
    MatchReason.LeagueNetwork -> stringResource(R.string.iptv_sports_match_league_network)
    is MatchReason.FromAddon -> stringResource(R.string.iptv_sports_from_addon, addon)
    is MatchReason.Video -> videoReasonText(kind, from, clock)
    is MatchReason.Legacy -> text
}

/** A replay or highlight kind in the current language. */
@Composable
fun videoKindText(kind: VideoKind): String = stringResource(
    when (kind) {
        VideoKind.FULL_GAME -> R.string.iptv_sports_video_full_game
        VideoKind.REPLAY -> R.string.iptv_sports_video_replay
        VideoKind.CONDENSED -> R.string.iptv_sports_video_condensed
        VideoKind.CONDENSED_GAME -> R.string.iptv_sports_video_condensed_game
        VideoKind.RECAP -> R.string.iptv_sports_video_recap
        VideoKind.HIGHLIGHTS -> R.string.iptv_sports_video_highlights
        VideoKind.PLAY -> R.string.iptv_sports_video_play
    }
)

/** What a replay or highlight is called in a list: its own title, or only its kind when scores are hidden (a title can tell the result). */
@Composable
internal fun replayName(m: ChannelMatch, hideScores: Boolean): String {
    val kind = (m.how as? MatchReason.Video)?.kind
    return if (hideScores && kind != null) videoKindText(kind) else m.channel.name
}

@Composable
private fun videoReasonText(kind: VideoKind, from: String, clock: String?): String =
    listOfNotNull(videoKindText(kind), from, clock).joinToString(" · ")
