package com.nuvio.tv.updater

enum class UpdateChannel(val storedValue: String) {
    STABLE("stable"),
    BETA("beta");

    companion object {
        fun fromStoredValue(value: String?): UpdateChannel? = entries.firstOrNull {
            it.storedValue.equals(value, ignoreCase = true)
        }

        // Old versions silently enrolled prerelease installs. Only a local confirmation
        // can opt in to test builds, even when restoring a saved channel from another device.
        fun resolve(value: String?, betaConfirmed: Boolean): UpdateChannel =
            if (betaConfirmed && fromStoredValue(value) == BETA) BETA else STABLE
    }
}
