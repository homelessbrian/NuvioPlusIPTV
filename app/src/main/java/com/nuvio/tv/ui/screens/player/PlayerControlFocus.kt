package com.nuvio.tv.ui.screens.player

/** Main-thread, one-shot input between the remote event and Compose attaching its target. */
internal class PlayerControlFocus {
    var awaitingFocus = true
    var moves = 0
    var keepToggle = false
    private var right: Boolean? = null

    fun queue(towardsRight: Boolean) {
        if (right == null) right = towardsRight
    }

    fun takeDirection(): Boolean? = right.also { right = null }
    fun consumeToggle(): Boolean = keepToggle.also { keepToggle = false }

    fun reset() {
        awaitingFocus = true
        right = null
        keepToggle = false
    }
}
