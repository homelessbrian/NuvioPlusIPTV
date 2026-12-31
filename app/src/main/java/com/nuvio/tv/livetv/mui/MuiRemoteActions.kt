package com.nuvio.tv.livetv.mui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteScreen
import com.nuvio.tv.remote.host.RemoteActionHost

/**
 * The guide's side of Settings > Remote buttons (TV Guide). Without it, a changed button keeps its
 * normal action. OK and paging are the lists' own key handling, so those are pressed for them.
 */
@Composable
internal fun MuiGuideRemoteActions(
    enabled: Boolean,
    onChannelMenu: () -> Unit,
    onFullscreen: () -> Unit,
    onSearch: () -> Unit,
    onLastChannel: () -> Unit,
    onFavorite: () -> Unit,
    onStop: () -> Unit
) {
    val view = LocalView.current
    fun press(code: Int) {
        // Straight to the view, so a changed button can't be changed a second time.
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    RemoteActionHost(screen = RemoteScreen.TV_GUIDE, enabled = enabled) { action ->
        when (action) {
            RemoteAction.ACTIVATE -> press(KeyEvent.KEYCODE_DPAD_CENTER)
            RemoteAction.PAGE_UP -> press(KeyEvent.KEYCODE_PAGE_UP)
            RemoteAction.PAGE_DOWN -> press(KeyEvent.KEYCODE_PAGE_DOWN)
            RemoteAction.CHANNEL_MENU -> onChannelMenu()
            RemoteAction.RETURN_FULLSCREEN -> onFullscreen()
            RemoteAction.SEARCH -> onSearch()
            RemoteAction.LAST_CHANNEL -> onLastChannel()
            RemoteAction.TOGGLE_FAVORITE -> onFavorite()
            RemoteAction.STOP_PLAYBACK -> onStop()
            RemoteAction.NONE -> Unit
            else -> return@RemoteActionHost false
        }
        true
    }
}
