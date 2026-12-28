package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appOnboardingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_onboarding",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** How far this TV's first-time setup has got. */
data class AppOnboardingState(val hasSeenAuthQr: Boolean, val playlistSetupPending: Boolean) {
    /** Both marks are saved in one go, so while the first is missing the second is on its way too. */
    val needsPlaylistSetup: Boolean get() = playlistSetupPending || !hasSeenAuthQr
}

@Singleton
class AppOnboardingDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val dataStore = context.appOnboardingDataStore
    private val hasSeenAuthQrOnFirstLaunchKey = booleanPreferencesKey("has_seen_auth_qr_on_first_launch")

    private val playlistSetupPendingKey = booleanPreferencesKey("playlist_setup_pending")

    val state: Flow<AppOnboardingState> = dataStore.data.map { prefs ->
        AppOnboardingState(
            hasSeenAuthQr = prefs[hasSeenAuthQrOnFirstLaunchKey] ?: false,
            playlistSetupPending = prefs[playlistSetupPendingKey] ?: false
        )
    }

    /** The first time only, the playlist step comes next. A TV that was set up before never gets it. */
    suspend fun setHasSeenAuthQrOnFirstLaunch(value: Boolean) {
        dataStore.edit { prefs ->
            if (value && prefs[hasSeenAuthQrOnFirstLaunchKey] != true) prefs[playlistSetupPendingKey] = true
            prefs[hasSeenAuthQrOnFirstLaunchKey] = value
        }
    }

    suspend fun setPlaylistSetupDone() {
        dataStore.edit { prefs -> prefs[playlistSetupPendingKey] = false }
    }
}
