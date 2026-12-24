package com.nuvio.tv.livetv.ondemand

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** The last known answer, so the button doesn't flash on a page before the setting is read. */
@Volatile
private var lastShown = true

/** Settings › Downloads › Show Download button. Only the button on a title's page: the hold OK menus keep theirs. */
@Composable
internal fun downloadButtonShown(): Boolean {
    val app = LocalContext.current.applicationContext
    val setting = remember(app) {
        EntryPointAccessors.fromApplication(app, CalendarEntryPoint::class.java).liveTvPreferences().settings
            .map { it.showDownloadButton }.distinctUntilChanged().onEach { lastShown = it }
    }
    val shown by setting.collectAsStateWithLifecycle(initialValue = lastShown)
    return shown
}
