package com.nuvio.tv.ui.screens.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sync.StartupSyncService
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.local.ExperienceModeDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

internal enum class SetupPhase {
    /** Finding out whether anyone is signed in; over in a blink. */
    STARTING,

    /** Signed in: looking at what the account brings. */
    CHECKING,

    /** The account has a setup, and the rest of it is on its way. */
    WELCOME_BACK,

    /** Nothing to bring back: "What do you want to set up?" */
    CHOOSING,

    /** Set up already: straight on to the app. */
    DONE
}

/** The add-ons every new install starts with; they don't mean anyone has set anything up. */
private val STARTER_ADDONS = listOf("v3-cinemeta.strem.io", "opensubtitles-v3.strem.io")

/** The add-ons in [urls] that someone added themselves. */
internal fun addedAddons(urls: List<String>): List<String> =
    urls.filterNot { url -> STARTER_ADDONS.any { url.contains(it, ignoreCase = true) } }

/** Decides who sees first-time setup: never someone whose TV or account is already set up. */
@HiltViewModel
class SetupViewModel @Inject constructor(
    private val authManager: AuthManager,
    private val startupSync: StartupSyncService,
    private val liveTvSync: LiveTvCloudSync,
    private val liveTv: LiveTvPreferences,
    private val profiles: ProfileManager,
    experience: ExperienceModeDataStore,
    layout: LayoutPreferenceDataStore,
    debrid: DebridSettingsDataStore,
    addons: AddonPreferences
) : ViewModel() {
    private companion object {
        /** How long an account's setup is waited for before the choices are shown. */
        const val ACCOUNT_CHECK_MS = 8_000L
        const val SIGN_IN_CHECK_MS = 3_000L
    }

    val profile: Int get() = profiles.activeProfileId.value

    /** How many add-ons of their own this profile has. */
    val addonCount: StateFlow<Int> = addons.installedAddonUrls.map { addedAddons(it).size }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val setUpBefore: Flow<Boolean> = combine(
        combine(experience.mode, layout.hasChosenLayout) { mode, layoutChosen -> mode != null || layoutChosen },
        liveTv.playlists.map { it.isNotEmpty() },
        addons.installedAddonUrls.map { addedAddons(it).isNotEmpty() },
        debrid.settings.map {
            it.torboxApiKey.isNotBlank() || it.premiumizeApiKey.isNotBlank() || it.realDebridApiKey.isNotBlank()
        }
    ) { choices, playlists, ownAddons, debridKeys -> choices || playlists || ownAddons || debridKeys }.distinctUntilChanged()

    private val mutablePhase = MutableStateFlow(SetupPhase.STARTING)
    internal val phase: StateFlow<SetupPhase> = mutablePhase.asStateFlow()

    /** Something was opened, so the page stays until they leave it, whatever still comes in. */
    @Volatile private var inUse = false

    init {
        viewModelScope.launch { decide() }
    }

    private suspend fun decide() {
        if (setUpBefore.first()) return finish()
        withTimeoutOrNull(SIGN_IN_CHECK_MS) { authManager.authState.first { it !is AuthState.Loading } }
        if (authManager.authState.value !is AuthState.FullAccount) {
            mutablePhase.value = SetupPhase.CHOOSING
            return
        }
        mutablePhase.value = SetupPhase.CHECKING
        val found = viewModelScope.launch {
            setUpBefore.first { it }
            if (mutablePhase.value == SetupPhase.CHECKING) mutablePhase.value = SetupPhase.WELCOME_BACK
        }
        withTimeoutOrNull(ACCOUNT_CHECK_MS) {
            startupSync.awaitAccountPulled()
            liveTvSync.awaitChecked()
        }
        found.cancel()
        // Too slow or no internet, but it has started coming in: the rest follows inside the app.
        if (setUpBefore.first()) return finish()
        mutablePhase.value = SetupPhase.CHOOSING
        // A setup that comes in late closes the page by itself, unless they've begun setting up here.
        setUpBefore.first { it }
        if (!inUse) finish()
    }

    private fun finish() {
        mutablePhase.value = SetupPhase.DONE
    }

    fun begin() {
        inUse = true
    }

    fun setNuTube(on: Boolean) {
        viewModelScope.launch { liveTv.updateSettings { it.copy(videosEnabled = on) } }
    }

    fun setMusic(on: Boolean) {
        viewModelScope.launch { liveTv.updateSettings { it.copy(musicEnabled = on) } }
    }
}
