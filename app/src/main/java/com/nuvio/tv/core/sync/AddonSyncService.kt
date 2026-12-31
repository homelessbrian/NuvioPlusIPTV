package com.nuvio.tv.core.sync

import android.util.Log
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.remote.supabase.SupabaseAddon
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.addJsonObject
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "AddonSyncService"

/**
 * What a push sends after the [account]'s own add-ons: everything while it has none, else only what was added here.
 * The add-ons every new device starts with don't count as added.
 */
internal fun addonsNewToAccount(
    local: List<String>,
    account: List<String>,
    defaults: Collection<String>,
    key: (String) -> String
): List<String> {
    if (account.isEmpty()) return local
    val known = (account + defaults).mapTo(HashSet(), key)
    return local.filter { key(it) !in known }
}

@Singleton
class AddonSyncService @Inject constructor(
    private val postgrest: Postgrest,
    private val authManager: AuthManager,
    private val addonPreferences: AddonPreferences,
    private val profileManager: ProfileManager,
    private val syncClientIdentity: SyncClientIdentity
) {
    private val listLock = Mutex()

    /** Account and profile of the list read last, until it's on this device or something newer was sent. */
    @Volatile
    private var lastRead: Pair<String, Int>? = null

    private suspend fun <T> withJwtRefreshRetry(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: Exception) {
            if (!authManager.refreshSessionIfJwtExpired(e)) throw e
            block()
        }
    }

    /**
     * Push local addon URLs to Supabase via RPC.
     * Uses a SECURITY DEFINER function to handle RLS for linked devices.
     *
     * The server drops whatever a push leaves out. So until this device has the account's list, only what was added
     * here is sent, after the account's own add-ons.
     */
    suspend fun pushToRemote(): Result<Unit> = withContext(Dispatchers.IO) { listLock.withLock { send() } }

    private suspend fun send(): Result<Unit> {
        return try {
            val activeProfile = profileManager.activeProfile
            val profileId = profileManager.activeProfileId.value
            Log.d(TAG, "pushToRemote: activeProfile=${activeProfile?.id} isPrimary=${activeProfile?.isPrimary} usesPrimaryAddons=${activeProfile?.usesPrimaryAddons} profileId=$profileId")

            if (activeProfile != null && !activeProfile.isPrimary && activeProfile.usesPrimaryAddons) {
                Log.d(TAG, "Profile ${activeProfile.id} uses primary addons, skipping push")
                return Result.success(Unit)
            }

            val localUrls = addonPreferences.installedAddonUrls.first()
            val userSetNames = addonPreferences.userSetNames.first()
            val enabledStates = addonPreferences.addonEnabledStates.first()
            Log.d(TAG, "pushToRemote: localUrls count=${localUrls.size} for profile $profileId")

            val listAccount = addonPreferences.listAccount()
            val account = authManager.getEffectiveUserId(fallbackToOwnIdOnFailure = false)
            if (account == null && listAccount == null) {
                return Result.failure(IllegalStateException("Unable to resolve sync owner for addon sync"))
            }
            val accountAddons = if (account != null && account != listAccount) readAccountAddons(account, profileId) else emptyList()
            val sentUrls = addonsNewToAccount(
                local = localUrls,
                account = accountAddons.map { it.url },
                defaults = addonPreferences.getDefaultAddons(),
                key = { canonicalizeUrl(it).lowercase() }
            )
            if (accountAddons.isNotEmpty() && sentUrls.isEmpty()) {
                Log.d(TAG, "pushToRemote: nothing new for profile $profileId before its first read")
                return Result.success(Unit)
            }

            val params = buildJsonObject {
                put("p_addons", buildJsonArray {
                    accountAddons.forEachIndexed { index, addon ->
                        addJsonObject {
                            put("url", addon.url)
                            put("sort_order", index)
                            put("enabled", addon.enabled)
                            if (!addon.name.isNullOrBlank()) put("name", addon.name)
                        }
                    }
                    sentUrls.forEachIndexed { index, url ->
                        val canonicalUrl = canonicalizeUrl(url)
                        addJsonObject {
                            put("url", url)
                            put("sort_order", accountAddons.size + index)
                            put("enabled", enabledStates[canonicalUrl] ?: true)
                            val name = userSetNames[canonicalUrl] ?: userSetNames[url]
                            if (!name.isNullOrBlank()) {
                                put("name", name)
                            }
                        }
                    }
                })
                put("p_profile_id", profileId)
                putSyncOriginClientId(syncClientIdentity)
            }
            Log.d(TAG, "pushToRemote: calling RPC sync_push_addons with profile_id=$profileId")
            withJwtRefreshRetry {
                postgrest.rpc("sync_push_addons", params)
            }

            // A list read before this push is older than the account's now.
            lastRead = null
            Log.d(TAG, "Pushed ${accountAddons.size + sentUrls.size} addons to remote for profile $profileId")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to push addons to remote", e)
            Result.failure(e)
        }
    }

    private suspend fun readAccountAddons(userId: String, profileId: Int): List<SupabaseAddon> = withJwtRefreshRetry {
        postgrest.from("addons")
            .select { filter {
                eq("user_id", userId)
                eq("profile_id", profileId)
            } }
            .decodeList<SupabaseAddon>()
    }.sortedBy { it.sortOrder }

    /** The list handed out last is on this device now, so from here on a push may replace the account's. */
    suspend fun onAccountListApplied() {
        val (userId, profileId) = lastRead ?: return
        lastRead = null
        // The profile was switched while the list came in: it isn't this profile's list.
        val active = profileManager.activeProfile
        val activeId = if (active != null && !active.isPrimary && active.usesPrimaryAddons) 1 else profileManager.activeProfileId.value
        if (activeId != profileId) return
        addonPreferences.setListAccount(userId, profileId)
    }

    suspend fun getRemoteAddonUrls(): Result<List<String>> =
        withContext(Dispatchers.IO) { listLock.withLock { fetch() } }

    private suspend fun fetch(): Result<List<String>> {
        lastRead = null
        return try {
            val effectiveUserId = authManager.getEffectiveUserId(fallbackToOwnIdOnFailure = false)
                ?: return Result.failure(
                    IllegalStateException("Unable to resolve sync owner for addon sync")
                )

            val activeProfile = profileManager.activeProfile
            val profileId = if (activeProfile != null && !activeProfile.isPrimary && activeProfile.usesPrimaryAddons) 1
                            else profileManager.activeProfileId.value

            val remoteAddons = readAccountAddons(effectiveUserId, profileId)

            val nameMap = mutableMapOf<String, String>()
            val enabledMap = mutableMapOf<String, Boolean>()
            remoteAddons.forEach { addon ->
                val canonicalUrl = canonicalizeUrl(addon.url)
                if (!addon.name.isNullOrBlank()) {
                    nameMap[canonicalUrl] = addon.name
                }
                enabledMap[canonicalUrl] = addon.enabled
            }
            if (remoteAddons.isNotEmpty()) {
                addonPreferences.setUserSetNames(nameMap)
                addonPreferences.setAddonEnabledStates(enabledMap)
            }

            lastRead = effectiveUserId to profileId
            Result.success(remoteAddons.map { it.url })
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get remote addon URLs", e)
            Result.failure(e)
        }
    }

    private fun canonicalizeUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        val queryStart = trimmed.indexOf('?')
        val path = if (queryStart >= 0) trimmed.substring(0, queryStart) else trimmed
        val query = if (queryStart >= 0) trimmed.substring(queryStart) else ""
        val cleanPath = if (path.endsWith("/manifest.json", ignoreCase = true)) {
            path.dropLast("/manifest.json".length).trimEnd('/')
        } else {
            path.trimEnd('/')
        }
        return cleanPath + query
    }
}
