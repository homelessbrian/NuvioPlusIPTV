/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeAccountScopes.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.YouTubeSignInService
import java.security.MessageDigest
import com.nuvio.tv.core.profile.ProtectedProfilePreferences

class AccountScope internal constructor(internal val session: Any)

/**
 * The native engine has a single current account list. Load only the selected
 * Nuvio profile's list, never a previous profile or the Music section.
 */
object YouTubeAccountScopes {
    private const val TAG = "AccountScopes"
    private val lock = Any()

    @Volatile private var owner: Int? = null
    @Volatile private var activeSession: Any? = null
    internal fun currentOrNull() = activeSession?.let(::AccountScope)
    internal fun current() = checkNotNull(currentOrNull())
    internal fun active(scope: AccountScope) = scope.session === activeSession && owner != null
    private var saved: String? = null
    /** The slot the open sign-in was read from: the profile's own, or the shared one. */
    private var slot = 0
    private var musicSession: Any? = null
    private var musicProfile: Int? = null
    private var isMusic = false
    private fun store(context: Context): ProtectedProfilePreferences {
        val name = if (isMusic) "music_accounts" else "video_accounts"
        return ProtectedProfilePreferences(context, name, "nuvio.$name")
    }

    internal fun openMusic(context: Context, profile: Int, session: Any) = synchronized(lock) {
        if (session !== activeSession) load(context, profile, session, music = true)
        musicSession = session
        musicProfile = profile
        AccountScope(session)
    }

    internal fun closeMusic(session: Any) = synchronized(lock) {
        if (musicSession === session) {
            musicSession = null
            musicProfile = null
            close(session)
        }
    }

    internal fun leaveVideos(context: Context, profile: Int, session: Any) = synchronized(lock) {
        if (activeSession !== session) return@synchronized
        close(session)
        if (musicProfile == profile) musicSession?.let { load(context, profile, it, music = true) }
    }

    internal fun recover(context: Context, scope: AccountScope): Boolean = synchronized(lock) {
        if (!active(scope) || saved.isNullOrEmpty() || !isMusic) return@synchronized false
        signIn()?.importAccounts(saved) ?: return@synchronized false
        YouTubeServiceManager.instance().invalidateCache()
        accounts(context, scope).isNotEmpty()
    }

    internal fun open(context: Context, profile: Int, session: Any) = synchronized(lock) {
        load(context, profile, session, music = false)
    }

    private fun load(context: Context, profile: Int, session: Any, music: Boolean) {
        GlobalPreferences.instance(context.applicationContext)
        isMusic = music
        val service = requireNotNull(signIn())
        activeSession = null
        owner = null
        val store = store(context)
        val from = signIns(store).slotFor(profile)
        val blob = store.read(from)
        if (musicProfile != profile) YouTubeMpdServer.clear()
        YouTubeProgress.clearSession()
        service.importAccounts(blob)
        selectFirstIfNoneLocked(service)
        YouTubeServiceManager.instance().invalidateCache()
        saved = blob
        slot = from
        activeSession = session
        owner = profile
    }

    internal fun close(session: Any) = synchronized(lock) {
        if (activeSession === session) {
            activeSession = null
            owner = null
            saved = null
            signIn()?.importAccounts(null)
            YouTubeServiceManager.instance().invalidateCache()
            if (musicSession == null) YouTubeMpdServer.clear()
        }
    }

    internal val settingsProfile: Int? get() = owner
    internal fun file(name: String) = name + "_" + (owner ?: "inactive")

    private fun signIn(): YouTubeSignInService? =
        runCatching { YouTubeServiceManager.instance().signInService as? YouTubeSignInService }.getOrNull()

    /** A stable id for an account or profile in a list: a hash of its sign-in token and page, never the token itself. */
    fun keyOf(account: Account): String {
        val youTube = account as? YouTubeAccount
        val raw = if (youTube != null) "${youTube.refreshToken.orEmpty()}|${youTube.pageIdToken.orEmpty()}"
        else "${account.email.orEmpty()}|${account.name.orEmpty()}"
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).take(12)
            .joinToString("") { "%02x".format(it) }
    }

    fun engine(context: Context, scope: AccountScope): ServiceManager {
        ensure(context, scope)
        return YouTubeServiceManager.instance()
    }

    private fun ensure(context: Context, scope: AccountScope) {
        check(active(scope)) { "NuTube is closed" }
    }

    /** The accounts and profiles of [scope], with the one in use marked as selected. */
    fun accounts(context: Context, scope: AccountScope): List<Account> {
        GlobalPreferences.instance(context.applicationContext)
        ensure(context, scope)
        return runCatching { signIn()?.accounts.orEmpty().filterNotNull() }.getOrDefault(emptyList())
    }

    /** [scope] uses the profile with this [key]. */
    fun select(context: Context, scope: AccountScope, key: String) {
        synchronized(lock) {
            ensure(context, scope)
            val account = accounts(context, scope).firstOrNull { keyOf(it) == key } ?: return
            runCatching { signIn()?.selectAccount(account) }.onFailure { Log.w(TAG, "couldn't switch profile", it) }
            runCatching { YouTubeServiceManager.instance().invalidateCache() }
            saveLocked(context, scope)
        }
    }

    /** [scope] signed in (or its accounts changed in the engine): keep the saved copy up to date. */
    fun save(context: Context, scope: AccountScope) {
        synchronized(lock) {
            // A sign-in finishes on its own thread and NuTube may have used the engine in the
            // meantime. Make sure the engine really holds this scope before reading its export,
            // otherwise the new sign-in was silently dropped from the saved copy.
            ensure(context, scope)
            saveLocked(context, scope)
        }
    }

    /**
     * [scope] signs out of the Google login behind its selected profile, which takes that login's other profiles with
     * it. The other part keeps its own copy.
     */
    fun signOut(context: Context, scope: AccountScope) {
        synchronized(lock) {
            ensure(context, scope)
            val svc = signIn() ?: return
            val all = accounts(context, scope)
            val selected = all.firstOrNull { it.isSelected } ?: all.firstOrNull() ?: return
            val token = (selected as? YouTubeAccount)?.refreshToken
            all.filter { it === selected || (token != null && (it as? YouTubeAccount)?.refreshToken == token) }
                .forEach { runCatching { svc.removeAccount(it) }.onFailure { e -> Log.w(TAG, "couldn't remove account", e) } }
            selectFirstIfNoneLocked(svc)
            runCatching { YouTubeServiceManager.instance().invalidateCache() }
            // This empty export is intentional: the user asked for this scope to sign out.
            saveLocked(context, scope, allowEmpty = true)
        }
    }

    private fun selectFirstIfNoneLocked(svc: YouTubeSignInService) {
        val list = runCatching { svc.accounts.orEmpty().filterNotNull() }.getOrDefault(emptyList())
        if (list.isNotEmpty() && list.none { it.isSelected }) {
            runCatching { svc.selectAccount(list.first()) }
        }
    }

    private fun saveLocked(context: Context, scope: AccountScope, allowEmpty: Boolean = false) {
        ensure(context, scope)
        val profile = owner ?: return
        val exported = signIn()?.exportAccounts()?.ifBlank { null }
        if ((exported == null && !allowEmpty) || exported == saved) return
        store(context).write(slot, exported)
        saved = exported
        // Signed out of the shared one: the next sign-in here is this profile's own again.
        if (exported == null) slot = profile
    }

    private fun signIns(store: ProtectedProfilePreferences) = SharedSignIn(store::read, store::write)

    /** [scope]'s sign-in is the one that applies to all profiles. */
    fun isShared(scope: AccountScope): Boolean = synchronized(lock) {
        active(scope) && slot == SharedSignIn.SHARED
    }

    /** Whether [scope] can offer "Applies to"; see [SharedSignIn.canShare]. */
    fun canShare(context: Context, scope: AccountScope): Boolean = synchronized(lock) {
        active(scope) && signIns(store(context)).canShare(owner ?: 0)
    }

    /** Makes [scope]'s sign-in apply to all profiles, or to this profile only. */
    fun setShared(context: Context, scope: AccountScope, shared: Boolean) {
        synchronized(lock) {
            ensure(context, scope)
            saveLocked(context, scope)
            val profile = owner?.takeIf { it > 0 } ?: return
            val signedIn = saved ?: return
            val signIns = signIns(store(context))
            if (shared && !signIns.canShare(profile)) return
            if (shared) signIns.share(profile, signedIn) else signIns.keep(profile, signedIn)
            slot = if (shared) SharedSignIn.SHARED else profile
        }
    }
}
