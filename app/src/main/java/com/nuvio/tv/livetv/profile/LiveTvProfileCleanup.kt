package com.nuvio.tv.livetv.profile

import android.util.Log
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking

/**
 * A removed profile's Live TV choices go with it, also when it was deleted on another device:
 * profile ids are reused. A [Provider] because [LiveTvPreferences] itself needs ProfileManager.
 */
@Singleton
class LiveTvProfileCleanup @Inject constructor(
    private val preferences: Provider<LiveTvPreferences>
) : ProfileScopedCredentialStore {
    /** Called off the main thread, and done on return, before the id can be used again. */
    override fun removeProfile(profileId: Int) {
        runCatching { runBlocking { preferences.get().stopMatching(profileId, keepCopy = false) } }
            .onFailure { Log.w("LiveTvProfileCleanup", "Could not clear Live TV data of a removed profile", it) }
    }

    /** Signing out leaves this TV's Live TV setup, as before. */
    override fun clearAllProfiles() = Unit
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LiveTvProfileCleanupModule {
    @Binds @IntoSet
    abstract fun profileStore(cleanup: LiveTvProfileCleanup): ProfileScopedCredentialStore
}
