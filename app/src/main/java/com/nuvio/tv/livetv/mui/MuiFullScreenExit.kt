package com.nuvio.tv.livetv.mui

/**
 * Leaving full screen. One Back can arrive twice: Android 16 gives it to the player when the button goes down and to the
 * back handler when it comes up, while full screen is still fading out. A highlight that ends is reported twice as well. The
 * second one used to leave for the Live TV list, which forgot the game Sports was about to put the highlight on.
 */
internal class MuiFullScreenExit {
    enum class To { SPORTS, LIST, ALREADY_LEFT }

    private var leftForSports = false

    /** [takeReturnToSports]: true (once) when full screen was opened from Sports. */
    fun leave(takeReturnToSports: () -> Boolean): To = when {
        leftForSports -> To.ALREADY_LEFT
        takeReturnToSports() -> { leftForSports = true; To.SPORTS }
        else -> To.LIST
    }

    /** Full screen was asked for again before the screen had gone. */
    fun openedAgain() { leftForSports = false }

    companion object {
        private const val SAME_PRESS_MS = 1_000L

        /** A Back that opened a page [openedMs] ago and is still [held]: letting go of it is not a second Back for that page. */
        fun samePress(held: Boolean, openedMs: Long): Boolean = held && openedMs < SAME_PRESS_MS
    }
}
