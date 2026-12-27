package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.settings.sharing.SharingField
import com.nuvio.tv.settings.sharing.SharingRules
import com.nuvio.tv.settings.sharing.SharingScope

/** Who a settings row is for, and which devices get it. A row may stand for several stored choices. */
/** USUAL: the row's choices differ only because they start out that way. MIXED: a person made them differ. */
internal enum class ChoiceProfiles { ALL, ONE, MIXED, USUAL }
internal enum class ChoiceDevices { ALL, THIS, MIXED, USUAL }

internal data class ChoiceState(
    val profiles: ChoiceProfiles,
    val devices: ChoiceDevices,
    val canChangeProfiles: Boolean,
    val canChangeDevices: Boolean,
    /** Sent to every device whatever is chosen (the parental lock). */
    val always: Boolean = false,
) {
    val editable: Boolean get() = canChangeProfiles || canChangeDevices
}

/** The parental lock always goes to every device, so it is shown but can't be changed here. */
private val ALWAYS_SENT = setOf("live/parental_pin", "live/lock_adult_content", "live/lock_logins")

internal fun choiceState(fields: List<SharingField>, rules: SharingRules, profile: Int): ChoiceState {
    require(fields.isNotEmpty())
    if (fields.all { it.id in ALWAYS_SENT }) {
        return ChoiceState(ChoiceProfiles.ALL, ChoiceDevices.ALL, canChangeProfiles = false, canChangeDevices = false, always = true)
    }
    val scopes = fields.map { rules.scope(it, profile) }.toSet()
    val sent = fields.map { rules.canSync(it, profile) }.toSet()
    val usualScopes = fields.all {
        rules.scope(it, profile) == if (!it.profiled || it.defaultAllProfiles) SharingScope.ALL_PROFILES else SharingScope.THIS_PROFILE
    }
    val usualSent = fields.all { rules.canSync(it, profile) == rules.sentByDefault(it, profile) }
    return ChoiceState(
        profiles = when (scopes.singleOrNull()) {
            SharingScope.ALL_PROFILES -> ChoiceProfiles.ALL
            SharingScope.THIS_PROFILE -> ChoiceProfiles.ONE
            null -> if (usualScopes) ChoiceProfiles.USUAL else ChoiceProfiles.MIXED
        },
        devices = when (sent.singleOrNull()) {
            true -> ChoiceDevices.ALL
            false -> ChoiceDevices.THIS
            null -> if (usualSent) ChoiceDevices.USUAL else ChoiceDevices.MIXED
        },
        canChangeProfiles = fields.any { it.canCopy },
        canChangeDevices = fields.any { !it.ownerManaged && it.deviceOnly == null },
    )
}
