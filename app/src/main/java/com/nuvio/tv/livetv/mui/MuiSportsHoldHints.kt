package com.nuvio.tv.livetv.mui

import com.nuvio.tv.R

// What Hold OK does on a game, for the hint lines: with OK playing a live game it shows the game
// instead, and with the Sports video window off it goes full screen.

internal fun holdOkSectionsHint(live: Boolean, okPlays: Boolean, videoWindow: Boolean): Int = when {
    okPlays && live -> R.string.msp_sections_hint_ok_plays
    videoWindow -> R.string.msp_sections_hint
    else -> R.string.msp_sections_hint_full
}

internal fun holdOkChannelsHint(live: Boolean, okPlays: Boolean, videoWindow: Boolean): Int = when {
    okPlays && live -> R.string.msp_on_n_channels_ok_plays
    videoWindow -> R.string.msp_on_n_channels_hold
    else -> R.string.msp_on_n_channels_hold_full
}
