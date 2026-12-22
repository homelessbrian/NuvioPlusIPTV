package com.nuvio.tv.livetv.mui

import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nuvio.tv.RemoteMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.graphics.layer.drawLayer as drawRecorded

/** A card with its caption, painted once and shown again on every later frame. */
internal class CardPicture(val layer: GraphicsLayer) {
    var stamp: Any? = null
    /** The card's own height, without the caption. */
    var height = 0f
    /** What the card is painted from, and the arrivals that was worked out from. */
    var art: List<Any?> = emptyList()
    var artAt = -1
}

/** One row's painted cards. [key] is the row's key in the page's list. */
internal class CardRow(val key: String) {
    val pictures = LinkedHashMap<String, CardPicture>()
    /** Changes when a card was painted, so whoever draws the row's cards draws again. */
    val changes = mutableIntStateOf(0)
    /** How tall the cards are, once the row is measured. */
    val height = mutableFloatStateOf(0f)
    /** How many cards fit across the row. */
    var across = 0

    /** Gives cards back; the next time the row is drawn it does without them. */
    fun release(graphics: GraphicsContext, unless: (String) -> Boolean = { false }) {
        val each = pictures.entries.iterator()
        while (each.hasNext()) {
            val (id, picture) = each.next()
            if (unless(id)) continue
            graphics.releaseGraphicsLayer(picture.layer)
            each.remove()
        }
    }
}

/**
 * Keeps painted cards painted. Android only finishes a picture once something draws it, and throws it away
 * as soon as nothing does, so a row coming into view had to paint all of its cards in that one frame. Cards that
 * are ready but out of sight are drawn here, where nothing of them shows, one new card a frame.
 */
internal class CardShelf {
    val rows = mutableStateListOf<CardRow>()
    /** Goes up when the cards were given back while the app was away, so the rows prepare theirs again. */
    val round = mutableIntStateOf(0)
    private var emptied = false
    private val turn = Mutex()

    /** Runs [work] when it is its turn: after the frame that answers a press, and one painted card a frame for the page. */
    suspend fun paint(row: CardRow, work: () -> Boolean) = turn.withLock {
        val wait = RemoteMotion.pressedAt + CLEAR_MS - SystemClock.uptimeMillis()
        if (wait > 0L) delay(wait)
        if (work()) {
            row.changes.intValue++
            withFrameNanos { }
        }
    }

    fun empty(graphics: GraphicsContext) {
        rows.forEach {
            it.release(graphics)
            it.changes.intValue++
        }
        emptied = true
    }

    fun refill() {
        if (emptied) round.intValue++
        emptied = false
    }

    private companion object {
        const val CLEAR_MS = 32L
    }
}

/** Draws [pictures] with none of them showing, which is enough for Android to finish and keep them. */
internal fun DrawScope.drawUnseen(pictures: Collection<CardPicture>) {
    if (pictures.isNotEmpty()) clipRect(0f, 0f, 0f, 0f) { pictures.forEach { drawRecorded(it.layer) } }
}

/** Where the cards of rows above and below the screen are kept (a row on screen keeps its own, see [MuiGameStrip]). */
@Composable
internal fun CardShelfRoom(shelf: CardShelf, list: LazyListState) {
    val graphics = LocalGraphicsContext.current
    val shown by remember(list) { derivedStateOf { list.layoutInfo.visibleItemsInfo.mapTo(HashSet()) { it.key } } }
    // Android drops every picture when the app leaves the screen; painting them all again in the first frame back would show.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { shelf.empty(graphics) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { shelf.refill() }
    Spacer(Modifier.size(1.dp).graphicsLayer { clip = true }.drawBehind {
        for (row in shelf.rows) if (row.key !in shown) {
            row.changes.intValue // Draw again when this row's cards change.
            drawUnseen(row.pictures.values)
        }
    })
}
