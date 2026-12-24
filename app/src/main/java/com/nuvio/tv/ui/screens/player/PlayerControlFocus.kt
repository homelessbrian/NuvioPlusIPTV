package com.nuvio.tv.ui.screens.player

/** Main-thread, one-shot input between the remote event and Compose attaching its target. */
internal class PlayerControlFocus {
    var awaitingFocus = true
    var moves = 0
    var keepToggle = false
    private var right: Boolean? = null

    private var arrow: Int? = null

    // A held Back belongs to the menu that received its down, even if the
    // collapsing row changes composition before key-up.
    private var menuBack: Int? = null

    // OK pauses or resumes on key-down, and Play can take focus before key-up.
    // Buttons click on key-up, so the rest of that press must not reach them.
    private var confirm: Int? = null

    fun beginConfirm(key: Int) {
        confirm = key
    }

    /** True while [key] still belongs to the press that already paused or resumed. */
    fun ownsConfirm(key: Int, released: Boolean, repeatCount: Int): Boolean {
        if (confirm != key) return false
        if (released) {
            confirm = null
            return true
        }
        if (repeatCount > 0) return true
        // A new press: the earlier release never arrived.
        confirm = null
        return false
    }

    fun beginMenuBack(key: Int) {
        menuBack = key
    }

    fun finishMenuBack(key: Int): Boolean {
        if (menuBack != key) return false
        menuBack = null
        return true
    }

    fun releaseArrow(key: Int): Boolean {
        if (key != arrow) return false
        arrow = null
        return true
    }

    fun queue(towardsRight: Boolean, key: Int = 0) {
        arrow = key
        if (right == null) right = towardsRight
    }

    fun takeDirection(): Boolean? = right.also { right = null }
    fun consumeToggle(): Boolean = keepToggle.also { keepToggle = false }

    /** Leave subsequent keys to normal dispatch even if no button could attach. */
    fun stopWaiting() {
        awaitingFocus = false
        right = null
        // A consumed down still owns its key-up.
    }

    fun reset(preserveMenuBack: Boolean = false) {
        awaitingFocus = true
        if (!preserveMenuBack) menuBack = null
        arrow = null
        right = null
        keepToggle = false
    }
}

internal fun PlayerUiState.controlsVisible(postPlayVisible: Boolean): Boolean =
    showControls && error == null &&
        !showLoadingOverlay && !showPauseOverlay &&
        !showStreamInfoOverlay &&
        !showSubtitleStylePanel &&
        !showSubtitleDelayOverlay &&
        !showEpisodesPanel &&
        !showSourcesPanel && !showChaptersPanel &&
        !showPartyPanel &&
        !showAudioOverlay &&
        !showSubtitleOverlay &&
        !(showSpeedDialog || showDiscTitlesDialog) &&
        !postPlayVisible &&
        postPlayMode !is PostPlayMode.StillWatching
