package com.nuvio.vpn.android

import com.nuvio.vpn.core.ProtectionMode
import com.nuvio.vpn.core.VpnPreferences
import org.robolectric.RuntimeEnvironment

/** Sets the VPN mode for a test outside this package. No tunnel exists, so VPN traffic fails. */
internal fun useVpnModeForTest(mode: ProtectionMode) {
    val context = RuntimeEnvironment.getApplication()
    VpnPlaybackProtection.initialize(context)
    VpnPlaybackProtection.setActiveUserProfile(1)
    AndroidVpnSettings(context).save(
        if (mode == ProtectionMode.OFF) VpnPreferences.defaults()
        else VpnPreferences(mode, "00000000-0000-0000-0000-000000000001")
    )
}
