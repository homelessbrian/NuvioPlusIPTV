package com.nuvio.tv.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer

/**
 * A highlighted card asks its lazy list to keep it ("pin" it). When the list has already removed that item, Compose
 * throws from the key press and the app closes. There is nothing left to keep then, so the request is ignored.
 */
internal class PresentItemPin(private val item: PinnableContainer) : PinnableContainer {
    override fun pin(): PinnableContainer.PinnedHandle = try {
        item.pin()
    } catch (_: IllegalStateException) {
        PinnableContainer.PinnedHandle { }
    }
}

/** Goes directly inside a lazy list's item, around everything in it that can be highlighted. */
@Composable
internal fun PinWhilePresent(content: @Composable () -> Unit) {
    val item = LocalPinnableContainer.current
    val pin = remember(item) { item?.let(::PresentItemPin) }
    CompositionLocalProvider(LocalPinnableContainer provides pin, content = content)
}
