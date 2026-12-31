package com.nuvio.tv.settings.sharing

import com.nuvio.tv.core.sync.shouldExcludePreferenceFromProfileSettingsSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.*

/** User-facing categories, shared by the copy and automatic-sharing screens. */
internal enum class SharingCategory(val title: String) {
    PROFILES("Profiles & parental controls"), CHANNELS("Live TV & channels"), GUIDE("Guide & catch-up"),
    SPORTS("Sports"), ON_DEMAND("On Demand"), MUSIC("Music"), NUTUBE("NuTube"), HOME("Home, menu & Calendar"), PLAYBACK("Playback"),
    APPEARANCE("Appearance & accessibility"), RECORDINGS("Recordings, downloads & storage"),
    SERVICES("Accounts, addons & integrations"), NETWORK("VPN & network"), REMOTE("Remote & input"),
    ADVANCED("Updates, privacy & advanced")
}

internal data class SharingField(
    val owner: String,
    val key: String,
    val label: String,
    val category: SharingCategory,
    val section: String,
    val profiled: Boolean,
    val performance: Boolean = false,
    val deviceOnly: String? = null,
    val path: List<String> = emptyList(),
    val defaultAllProfiles: Boolean = false,
    val coreFeature: String? = null,
    val valueType: String? = null,
    val ownerManaged:Boolean = false,
) {
    val id: String = owner + "/" + key + if (path.isEmpty()) "" else "#" + path.joinToString(".")
    val defaultSync: Boolean get() = !performance && deviceOnly == null && !ownerManaged
    val canCopy: Boolean get() = profiled && !ownerManaged
    val boxOrScreen: Boolean get() = "$owner/$key" in BOX_OR_SCREEN
    /** Signing in to a Nuvio account already carries this one, per profile. */
    val nuvioSynced: Boolean get() = owner.startsWith("profile:") && coreFeature != null &&
        (key in HOME_CATALOG_SYNCED || !shouldExcludePreferenceFromProfileSettingsSync(coreFeature, key))
    // These owners have no legacy sync path. Their individual switches are authoritative.
    val directBridge: Boolean get() = MediaSharing.owns(owner) || owner == "profile:library_preferences" || owner == "profile:discover_selection"
    val canBridge: Boolean get() = !ownerManaged && deviceOnly == null && !(owner == "live" && !profiled && key!="remote_buttons_v1")
}

/** Left out of Nuvio's settings sync, but its Home catalog sync carries them. */
private val HOME_CATALOG_SYNCED = setOf("home_catalog_order_keys", "disabled_home_catalog_keys", "custom_catalog_titles")

/**
 * Nuvio settings that depend on the box's strength, its screen or its decoder. Each TV keeps its own
 * unless someone shares it, so one TV's choice doesn't land on a weaker one.
 */
private val BOX_OR_SCREEN: Set<String> = listOf(
    "profile:layout_settings" to """card_depth_cast_enabled
        card_depth_continue_watching_enabled
        card_depth_edge_coverage
        card_depth_edge_strength
        card_depth_enabled
        card_depth_episode_cards_enabled
        card_depth_posters_enabled
        card_depth_sheen_strength
        card_depth_trailers_enabled
        focused_poster_backdrop_expand_delay_seconds
        focused_poster_backdrop_expand_enabled
        focused_poster_backdrop_trailer_enabled
        focused_poster_backdrop_trailer_playback_target
        glass_sidepanel_enabled
        modern_sidebar_blur_enabled
        modern_sidebar_glass
        blur_continue_watching_next_up
        blur_unwatched_episodes""",
    "profile:trailer_settings" to """trailer_enabled
        trailer_play_in_background""",
    "profile:player_settings" to """libass_render_mode
        libass_render_scale
        preload_next_episode_sources
        subtitle_hdr_brightness
        subtitle_hdr_dim_player_controls
        subtitle_hdr_style_enabled
        subtitle_hdr_text_color""",
    "profile:debrid_settings" to """instant_playback_preparation_limit
        stream_hdr_filter
        stream_codec_filter
        stream_dolby_vision_filter
        stream_minimum_quality""",
    "profile:ambient_mode_settings" to """ambient_enabled""",
).flatMapTo(HashSet()) { (owner, keys) -> keys.trim().split(Regex("\\s+")).map { "$owner/$it" } }

internal enum class SharingScope { THIS_PROFILE, ALL_PROFILES }

/** Local policy only. Values and credentials never enter this document. */
internal data class SharingRules(
    val sync: Map<String, Boolean> = emptyMap(),
    val allProfiles: Set<String> = emptySet(),
    val individual: Set<String> = emptySet(),
    val revision: Long = 0,
    val managed: Set<String> = emptySet(),
    val switches: Map<String, String> = emptyMap(),
    /** Profiles whose held-back values have already gone to the Nuvio account once. */
    val handedBack: Set<String> = emptySet(),
    /** Settings shared from this TV whose value has yet to reach the Nuvio account: this TV's value wins. */
    val toSend: Set<String> = emptySet(),
    /** Settings another TV shared whose value has yet to be fetched here: this TV's old value must not go up. */
    val toFetch: Set<String> = emptySet(),
) {
    private fun own(field: SharingField, profile: Int) = "${field.id}@${if(field.profiled) profile else 1}"
    fun scope(field: SharingField, profile: Int): SharingScope = when {
        !field.profiled -> SharingScope.ALL_PROFILES
        own(field, profile) in individual -> SharingScope.THIS_PROFILE
        field.id in allProfiles -> SharingScope.ALL_PROFILES
        else -> if (field.defaultAllProfiles) SharingScope.ALL_PROFILES else SharingScope.THIS_PROFILE
    }
    fun isManaged(field: SharingField, profile: Int): Boolean = own(field, profile) in managed || isExplicit(field,profile)
    fun join(field: SharingField, profile: Int): SharingRules = copy(allProfiles = allProfiles + field.id, individual = individual - own(field, profile), managed = managed + own(field, profile), revision = revision + 1)
    fun manage(field: SharingField, profile: Int): SharingRules = copy(managed = managed + own(field, profile), revision = revision + 1)
    fun isExplicit(field: SharingField, profile: Int): Boolean = field.id in allProfiles || own(field, profile) in individual
    fun syncChoice(field: SharingField, profile: Int): Boolean? =
        sync[if (scope(field, profile) == SharingScope.ALL_PROFILES) field.id else own(field, profile)]
    fun canSync(field: SharingField, profile: Int, legacy: Boolean? = null): Boolean =
        (!field.ownerManaged && field.deviceOnly == null && (syncChoice(field, profile) ?: SharingPolicy.legacyChoice(field) ?: legacy ?: sentByDefault(field, profile)))
    /**
     * Nuvio's account carries it, so this app's sync leaves it alone. A value picked for all profiles is
     * the exception: Nuvio keeps one per profile, and another profile's copy would overwrite it.
     */
    fun handledByNuvio(field: SharingField, profile: Int): Boolean =
        field.nuvioSynced && field.key !in HOME_CATALOG_SYNCED && scope(field, profile) == SharingScope.THIS_PROFILE
    fun sentByDefault(field: SharingField, profile: Int): Boolean =
        field.defaultSync || (handledByNuvio(field, profile) && !field.boxOrScreen)
    fun canSyncShared(field:SharingField,legacy:Boolean?=null):Boolean = (!field.ownerManaged && field.deviceOnly==null && (sync[field.id] ?: SharingPolicy.legacyChoice(field) ?: legacy ?: field.defaultSync))
    fun withSync(field: SharingField, profile: Int, on: Boolean): SharingRules {
        require(!field.ownerManaged && field.deviceOnly == null)
        val key = if (scope(field, profile) == SharingScope.ALL_PROFILES) field.id else own(field, profile)
        return copy(sync = sync + (key to on), revision = revision + 1)
    }
    fun withScope(field: SharingField, profile: Int, scope: SharingScope): SharingRules {
        require(field.canCopy)
        return when (scope) {
            SharingScope.THIS_PROFILE -> copy(individual = individual + own(field, profile), sync=sync+(own(field,profile) to (sync[own(field,profile)] ?: canSync(field,profile))), revision = revision + 1)
                .sendingFrom(field, profile)
            SharingScope.ALL_PROFILES -> copy(allProfiles = allProfiles + field.id,
                individual = individual - own(field,profile), sync=sync+(field.id to (sync[field.id] ?: canSync(field,profile))), revision = revision + 1)
                .settled(setOf(own(field, profile)))
        }
    }

    /** After a choice made on this TV: its value goes up to the Nuvio account, if that is what carries it. */
    fun sendingFrom(field: SharingField, profile: Int): SharingRules {
        val id = own(field, profile)
        return if (handledByNuvio(field, profile) && canSync(field, profile)) copy(toSend = toSend + id, toFetch = toFetch - id)
        else settled(setOf(id))
    }
    /**
     * After another TV's choice arrived. Also when this TV shared the setting already: it may have missed that
     * the other one held it back meanwhile, so its own value can be the old one.
     */
    fun fetchingFor(field: SharingField, profile: Int): SharingRules {
        val id = own(field, profile)
        return if (handledByNuvio(field, profile) && canSync(field, profile)) copy(toFetch = toFetch + id, toSend = toSend - id)
        else settled(setOf(id))
    }
    fun mustSend(field: SharingField, profile: Int): Boolean = own(field, profile) in toSend
    fun mustFetch(field: SharingField, profile: Int): Boolean = own(field, profile) in toFetch
    /** What [profile] has yet to exchange with the Nuvio account. */
    fun waiting(profile: Int): Set<String> = (toSend + toFetch).filterTo(HashSet()) { it.endsWith("@$profile") }
    fun settled(ids: Set<String>): SharingRules = copy(toSend = toSend - ids, toFetch = toFetch - ids)
    fun privateSyncOverrides(field:SharingField,profiles:Set<Int>):List<Int> = profiles.sorted().filter {
        field.canCopy && scope(field,it)==SharingScope.THIS_PROFILE && !isExplicit(field,it) && own(field,it) in sync
    }
    fun withoutProfile(profile: Int): SharingRules = copy(
        switches = switches.filterKeys { !it.endsWith("@$profile") },
        sync = sync.filterKeys { !it.endsWith("@$profile") },
        individual = individual.filterNot { it.endsWith("@$profile") }.toSet(),
        managed = managed.filterNot { it.endsWith("@$profile") }.toSet(),
        handedBack = handedBack - "$profile",
        toSend = toSend.filterNot { it.endsWith("@$profile") }.toSet(),
        toFetch = toFetch.filterNot { it.endsWith("@$profile") }.toSet(), revision = revision + 1)

    /**
     * Held off the Nuvio account until now, so what the account has for it is old: this TV's own value
     * wins the first time and is sent up.
     */
    fun heldBefore(field: SharingField, profile: Int): Boolean =
        "$profile" !in handedBack && !mustFetch(field, profile) && handledByNuvio(field, profile) && canSync(field, profile) &&
            (isManaged(field, profile) || !(syncChoice(field, profile) ?: SharingPolicy.legacyChoice(field) ?: field.defaultSync))
    fun handBack(profile: Int): SharingRules =
        if ("$profile" in handedBack) this else copy(handedBack = handedBack + "$profile", revision = revision + 1)

    fun encode(): String = buildJsonObject {
        put("version", 1)
        if (switches.isNotEmpty()) put("switches", JsonObject(switches.mapValues { JsonPrimitive(it.value) }))
        put("sync", JsonObject(sync.mapValues { JsonPrimitive(it.value) }))
        put("all", JsonArray(allProfiles.sorted().map(::JsonPrimitive)))
        put("individual", JsonArray(individual.sorted().map(::JsonPrimitive)))
        put("managed", JsonArray(managed.sorted().map(::JsonPrimitive)))
        if (handedBack.isNotEmpty()) put("back", JsonArray(handedBack.sorted().map(::JsonPrimitive)))
        if (toSend.isNotEmpty()) put("send", JsonArray(toSend.sorted().map(::JsonPrimitive)))
        if (toFetch.isNotEmpty()) put("fetch", JsonArray(toFetch.sorted().map(::JsonPrimitive)))
    }.toString()

    companion object {
        fun decode(text: String?): SharingRules = runCatching {
            if (text.isNullOrBlank()) return SharingRules()
            require(text.length <= 512 * 1024)
            val root = Json.parseToJsonElement(text).jsonObject
            require(root["version"]?.jsonPrimitive?.intOrNull == 1)
            fun keys(name: String): Set<String> = (root[name] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { k -> k.length <= 512 }
            }.toSet()
            val choices = (root["sync"] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.booleanOrNull?.let { key to it }
            }.toMap()
            SharingRules(choices, keys("all"), keys("individual"), managed = keys("managed"),
                switches = AccountSwitches.decode(root["switches"], local = true), handedBack = keys("back"), toSend = keys("send"), toFetch = keys("fetch"))
        }.getOrDefault(SharingRules())
    }
}

/** A JSON field patch, preserving siblings and unknown fields from newer clients. */
internal object SharingJson {
    fun objectOrNull(text: String?): JsonObject? = runCatching {
        if (text.isNullOrBlank()) null else Json.parseToJsonElement(text) as? JsonObject
    }.getOrNull()
    fun read(root: JsonElement?, path: List<String>): JsonElement? =
        path.fold(root) { node, key -> (node as? JsonObject)?.get(key) }
    fun patch(root: JsonObject, path: List<String>, value: JsonElement?): JsonObject {
        require(path.isNotEmpty())
        val key = path.first()
        val out = root.toMutableMap()
        if (path.size == 1) {
            if (value == null) out.remove(key) else out[key] = value
        } else {
            val before = (root[key] as? JsonObject) ?: JsonObject(emptyMap())
            val after = patch(before, path.drop(1), value)
            if (after.isEmpty()) out.remove(key) else out[key] = after
        }
        return JsonObject(out)
    }

    /** Reconcile only selected fields; missing values deliberately reset just that field. */
    fun copyFields(source: JsonObject, target: JsonObject, fields: List<List<String>>): JsonObject =
        fields.fold(target) { current, path -> patch(current, path, read(source, path)) }
}

internal data class SharingProfile(val id: Int, val name: String, val identity:String="")
internal data class SharingCopyPreview(
    val source: SharingProfile,
    val targets: List<SharingProfile>,
    val fields: List<SharingField>,
    val sourceValues: Map<String, JsonElement>,
    val targetValues: Map<Int, Map<String, JsonElement>>,
    val rulesRevision: Long,
    val account: String,
)

/** The host checks profile/account identity again before every commit. */
internal interface SharingValues {
    suspend fun profiles(): List<SharingProfile>
    fun accountIdentity(): String
    fun profileIdentity(profile:Int):String = ""
    suspend fun read(profile: Int, fields: List<SharingField>): Map<String, JsonElement>
    suspend fun write(profile: Int, fields: List<SharingField>, values: Map<String, JsonElement>, guard: () -> Unit = {})
    suspend fun refresh(profile: Int)
}

/** One-time copying is separate from continuous matching, and never copies history. */
internal class SharingCopy(private val values: SharingValues) {
    suspend fun preview(sourceId: Int, targetIds: Set<Int>, fields: List<SharingField>, rules: SharingRules): SharingCopyPreview {
        require(fields.isNotEmpty() && fields.all { it.canCopy })
        val profiles = values.profiles().associateBy { it.id }
        val source = profiles[sourceId] ?: error("The source profile is no longer available. Choose it again.")
        require(targetIds.isNotEmpty() && sourceId !in targetIds)
        val targets = targetIds.sorted().map {profiles[it] ?: error("A destination profile was removed. Choose the destinations again.")}
        val account = values.accountIdentity()
        val sourceValues = values.read(sourceId, fields)
        val targetsValues = targets.associate { it.id to values.read(it.id, fields) }
        check(values.accountIdentity() == account) { "The account changed. Review the copy again." }
        return SharingCopyPreview(source, targets, fields, sourceValues, targetsValues, rules.revision, account)
    }

    suspend fun apply(preview: SharingCopyPreview, rules: SharingRules, saveRules: suspend (SharingRules) -> Unit): SharingRules {
        check(rules.revision == preview.rulesRevision) { "Sharing choices changed. Review the copy again." }
        check(values.accountIdentity() == preview.account) { "The account changed. Review the copy again." }
        val currentProfiles = values.profiles().toSet()
        check(preview.source in currentProfiles && preview.targets.all { it in currentProfiles }) { "A profile changed. Review the copy again." }
        check(values.read(preview.source.id, preview.fields) == preview.sourceValues) { "The source settings changed. Review the copy again." }
        for (target in preview.targets) check(values.read(target.id, preview.fields) == preview.targetValues[target.id]) {
            "Destination settings changed. Review the copy again."
        }
        var next = rules
        for (target in preview.targets) for (field in preview.fields) next = AccountSwitches.chooseScope(next, field, target.id, SharingScope.THIS_PROFILE)
        // Detach just the selected settings, not unrelated choices in a legacy matched group.
        saveRules(next)
        val written = ArrayList<SharingProfile>()
        try {
            for (target in preview.targets) {
                check(values.accountIdentity() == preview.account) { "The account changed during the copy." }
                check(values.profiles().any { it == target }) { "A destination profile was removed." }
                written += target
                values.write(target.id, preview.fields, preview.sourceValues) { check(values.accountIdentity()==preview.account && values.profileIdentity(target.id)==target.identity) { "The account or profile changed during the copy." } }
            }
        } catch (failure: Exception) {
            // Never overwrite a newer edit during recovery, nor roll data into a new account.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            if (values.accountIdentity() == preview.account) {
                for (target in written.asReversed()) runCatching {
                    val current = values.read(target.id, preview.fields)
                    val before = preview.targetValues.getValue(target.id)
                    val owned = preview.fields.filter { current[it.id] == preview.sourceValues[it.id] && current[it.id] != before[it.id] }
                    if (owned.isNotEmpty()) values.write(target.id, owned, before) { check(values.accountIdentity()==preview.account) }
                }
                saveRules(rules)
            }
            }
            throw failure
        }
        preview.targets.forEach { values.refresh(it.id) }
        return next
    }
}
