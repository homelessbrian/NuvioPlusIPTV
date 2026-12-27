/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*
import kotlin.random.Random

/**
 * Only explicit sync switches travel here. A setting value is still carried by its
 * original owner, under the normal platform, profile and device-only restrictions.
 * Each flip gets a new id, even if a device missed the intervening off state.
 * L/R are local pending writes/reads. Neither marker ever leaves the device.
 */
internal object AccountSwitches {
    const val KEY = "setup_sync_switches_v1"
    /** In front of a setting's key: 1 is only this profile, 0 is all profiles. */
    private const val SCOPE = "scope/"
    private const val VPN = "live/vpn_profiles_v1"
    private val token = Regex("[01][0-9a-f]{16}")
    private val localToken = Regex("[LRA][01][0-9a-f]{16}")

    fun partKey(name: String) = if (name == "VPN") VPN else "part/$name"

    fun choose(rules: SharingRules, field: SharingField, profile: Int, on: Boolean): SharingRules {
        val key = if (rules.scope(field, profile) == SharingScope.ALL_PROFILES) field.id else field.id + "@" + profile
        return edit(rules.withSync(field, profile, on).manage(field, profile).sendingFrom(field, profile), key, on)
    }

    /**
     * All profiles or only this one, for a setting the Nuvio account carries: its value travels there, so the
     * choice itself has to travel here. Every other setting's choice goes along with its value.
     * [joining]: a profile that isn't the main one takes up what is already for all profiles.
     */
    fun chooseScope(rules: SharingRules, field: SharingField, profile: Int, scope: SharingScope, joining: Boolean = false): SharingRules {
        val next = if (joining) rules.join(field, profile).settled(setOf("${field.id}@$profile")) else rules.withScope(field, profile, scope).manage(field, profile)
        return if (scopeTravels(field) && next.canSync(field, profile)) edit(next, "$SCOPE${field.id}@$profile", scope == SharingScope.THIS_PROFILE)
        else next
    }

    private fun scopeTravels(field: SharingField) = field.canCopy && field.deviceOnly == null && field.nuvioSynced

    fun choosePart(rules: SharingRules, name: String, on: Boolean): SharingRules {
        if (name == "VPN") return choose(rules, SharingCatalog.byId.getValue(VPN), 1, on)
        return edit(rules.copy(revision = rules.revision + 1), partKey(name), on)
    }

    private fun edit(rules: SharingRules, key: String, on: Boolean): SharingRules {
        val id = Random.nextLong().toULong().toString(16).padStart(16, '0')
        return rules.copy(switches = rules.switches + (key to (if (on) "L1$id" else "L0$id")))
    }

    fun part(rules: SharingRules, name: String): Boolean? =
        if (name == "VPN") rules.sync[VPN] else rules.switches[partKey(name)]?.get(1)?.let { it == '1' }

    // Both platforms already exchange these values through seek_thumbs_*.
    // Do not let an older platform-specific shadow copy override the shared value.
    fun sharedSeek(field: SharingField): Boolean =
        field.key in setOf("enabled", "storage_mb", "when") &&
            field.owner in setOf("shared:seek_thumbnails", "native:seek_thumbnails") &&
            field.id in SharingPolicy.current.switches

    // These device-wide fields use different preference store names on TV and phone.
    private fun localKey(key: String): String {
        if (!key.startsWith("shared:seek_thumbnails/") && !key.startsWith("shared:livetv_dns/")) return key
        val native = "native:" + key.removePrefix("shared:")
        return if (native in SharingCatalog.byId) native else key
    }

    private fun wireKey(key: String): String =
        if (key.startsWith("native:seek_thumbnails/") || key.startsWith("native:livetv_dns/"))
            "shared:" + key.removePrefix("native:") else key

    fun decode(value: JsonElement?, local: Boolean = false): Map<String, String> {
        val entries = value as? JsonObject ?: return emptyMap()
        val pattern = if (local) localToken else token
        return buildMap {
            for ((key, raw) in entries) {
                val text = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
                if (key.length in 1..512 && pattern.matches(text)) put(key, text)
            }
        }
    }

    fun read(raw: String?): Map<String, String> = if (raw.isNullOrEmpty()) emptyMap()
        else decode(Json.parseToJsonElement(raw)).mapKeys { localKey(it.key) }

    /** A setting shared from here is announced once its value is in the Nuvio account, so others don't fetch too early. */
    fun encode(rules: SharingRules): String =
        JsonObject(rules.switches.filterKeys { it.removePrefix(SCOPE) !in rules.toSend }.mapKeys { wireKey(it.key) }.mapValues { JsonPrimitive(it.value.drop(1)) }).toString()

    /** A pending local flip wins until its upload succeeds. Unrelated switches merge independently. */
    fun receive(rules: SharingRules, remote: Map<String, String>): SharingRules {
        var next = rules
        val changes = rules.switches.toMutableMap()
        // Who a setting is for comes last: whether it is shared at all decides if it matters here.
        for ((key, value) in remote.entries.sortedBy { it.key.startsWith(SCOPE) }) {
            val saved = rules.switches[key]
            if (saved?.startsWith("L") == true || saved?.drop(1) == value) continue
            if (key.startsWith(SCOPE)) {
                val own = key.removePrefix(SCOPE)
                val field = SharingCatalog.byId[own.substringBeforeLast('@')]
                val profile = own.substringAfterLast('@').toIntOrNull() ?: 0
                // A TV that keeps the setting to itself also keeps its own choice of who it is for.
                if (field != null && scopeTravels(field) && profile in 1..20 && (next.canSync(field, profile) || next.sync[own] == true)) {
                    val scope = if (value[0] == '1') SharingScope.THIS_PROFILE else SharingScope.ALL_PROFILES
                    next = next.withScope(field, profile, scope).manage(field, profile).fetchingFor(field, profile)
                }
            } else if (!key.startsWith("part/")) {
                val field = SharingCatalog.byId[key.substringBeforeLast('@')]
                if (field != null) {
                    if (field.ownerManaged || field.deviceOnly != null) continue
                    val profile = if ('@' in key) key.substringAfterLast('@').toIntOrNull() ?: continue else 1
                    if (profile !in 1..20 || (!field.profiled && key != field.id)) continue
                    next = next.copy(sync = next.sync + (key to (value[0] == '1'))).manage(field, profile).fetchingFor(field, profile)
                }
            }
            // Preserve switches from the other platform without applying unknown fields.
            changes[key] = "R$value"
        }
        return if (changes == rules.switches) rules else next.copy(
            switches = changes, revision = rules.revision + 1)
    }

    fun acknowledge(rules: SharingRules, saved: Map<String, String>): SharingRules {
        val changes = rules.switches.mapValues { (key, value) ->
            if (value.drop(1) == saved[key]) "A" + value.drop(1) else value
        }
        return if (changes == rules.switches) rules else rules.copy(
            switches = changes, revision = rules.revision + 1)
    }

    /** On enable only, the device that flipped the switch supplies the initial value.
     * After successful reconciliation, ordinary three-way merges resume. */
    fun enabledValues(
        rules: SharingRules, merged: JsonObject, local: JsonObject, remote: JsonObject,
        partOf: (String) -> String?
    ): JsonObject {
        if (rules.switches.values.none { it.startsWith("L1") || it.startsWith("R1") }) return merged
        val out = merged.toMutableMap()
        for (key in local.keys + remote.keys) {
            if (key == KEY) continue
            val bridge = SharingTransfer.bridge(key)
            val alias = if (bridge == null) SharingTransfer.alias(key) else null
            val profile = bridge?.second ?: alias?.profile ?: key.substringAfterLast("_p", "").toIntOrNull() ?: 1
            val fields = when {
                bridge != null -> listOf(bridge.first)
                alias != null -> alias.fields
                else -> SharingCatalog.byOwner["live"].orEmpty().filter { it.key == key.removeSuffix("_all").removeSuffix("_p$profile") }
            }
            val group = partOf(key)?.let { rules.switches[partKey(it)] }
            fun origin(field: SharingField?): JsonElement? {
                val choice = if (field == null) null else {
                    val shared = SharingTransfer.isShared(key) || key.endsWith("_all") ||
                        rules.scope(field, profile) == SharingScope.ALL_PROFILES
                    rules.switches[if (shared) field.id else field.id + "@" + profile]
                }
                return when ((choice ?: group)?.take(2)) {
                    "L1" -> local[key]
                    "R1" -> remote[key]
                    else -> null
                }
            }
            if (fields.size <= 1 && fields.firstOrNull()?.path.isNullOrEmpty()) {
                origin(fields.firstOrNull())?.let { out[key] = it }
            } else {
                for (field in fields) {
                    val source = origin(field) ?: continue
                    val value = SharingSnapshot.read(source, field) ?: continue
                    SharingSnapshot.patch(out[key], listOf(field), mapOf(field.id to value))?.let { out[key] = it }
                }
            }
        }
        return JsonObject(out)
    }
}
