package com.nuvio.tv.ui.screens.settings

internal enum class SettingsRailGroup {
    YOU,
    LOOK,
    WATCH,
    EXTRAS,
    SERVICES,
    SYSTEM
}

internal enum class SettingsCategory(val group: SettingsRailGroup) {
    SEARCH(SettingsRailGroup.YOU),
    ACCOUNT(SettingsRailGroup.YOU),
    // Profiles & Sync: sync to other devices, backups and each setting's choices.
    SHARING(SettingsRailGroup.YOU),
    PROFILES(SettingsRailGroup.YOU),
    WATCH_PARTY(SettingsRailGroup.YOU),
    APPEARANCE(SettingsRailGroup.LOOK),
    LAYOUT(SettingsRailGroup.LOOK),
    SIDE_MENU(SettingsRailGroup.LOOK), // Live TV fork
    CONTENT_DISCOVERY(SettingsRailGroup.WATCH),
    PLAYBACK(SettingsRailGroup.WATCH),
    REMOTE_BUTTONS(SettingsRailGroup.WATCH), // Live TV fork
    // One menu entry for everything added; the pages below it are reached from there (ExtrasHubContent.kt).
    EXTRAS(SettingsRailGroup.EXTRAS),
    LIVE_TV(SettingsRailGroup.EXTRAS), // Live TV fork
    ON_DEMAND(SettingsRailGroup.EXTRAS), // Live TV fork
    // Every download choice: folders and quality for movies, NuTube videos and songs.
    DOWNLOADS(SettingsRailGroup.EXTRAS),
    SPORTS(SettingsRailGroup.EXTRAS), // Live TV fork
    MUSIC(SettingsRailGroup.EXTRAS),
    NUTUBE(SettingsRailGroup.EXTRAS),
    CALENDAR(SettingsRailGroup.EXTRAS), // Live TV fork
    VPN(SettingsRailGroup.EXTRAS),
    INTEGRATION(SettingsRailGroup.SERVICES),
    TRACKING(SettingsRailGroup.SERVICES),
    ADVANCED(SettingsRailGroup.SYSTEM),
    ABOUT(SettingsRailGroup.SYSTEM),
    DEBUG(SettingsRailGroup.SYSTEM),
    EXPERIENCE(SettingsRailGroup.SYSTEM)
}

internal fun visibleSettingsCategories(
    isPrimaryProfile: Boolean,
    isEssentialMode: Boolean,
    isDebugBuild: Boolean,
    isWatchPartyAvailable: Boolean = false
): List<SettingsCategory> = SettingsCategory.entries.filter { category ->
    when (category) {
        SettingsCategory.ACCOUNT -> isPrimaryProfile
        SettingsCategory.PROFILES -> isPrimaryProfile
        SettingsCategory.WATCH_PARTY -> isWatchPartyAvailable
        SettingsCategory.DEBUG -> isDebugBuild && !isEssentialMode
        SettingsCategory.EXPERIENCE -> false
        SettingsCategory.NUTUBE -> com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE
        else -> true
    }
}

internal fun List<SettingsCategory>.startsNewGroup(index: Int): Boolean =
    index > 0 && this[index - 1].group != this[index].group
