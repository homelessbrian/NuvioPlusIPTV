package com.nuvio.tv.settings.sharing

import com.nuvio.tv.R
import com.nuvio.tv.livetv.sync.SyncPart
import com.nuvio.tv.livetv.sync.SyncParts

/** Messages on the Profiles & Sync page are shown translated; unknown errors get the general one. */
internal object SharingMessages {
    private val known: Map<String, Int> = mapOf(
        "Open the main profile to change other profiles." to R.string.sharing_err_main_profile_change,
        "This profile was removed." to R.string.sharing_err_profile_removed,
        "Settings could not be saved." to R.string.sharing_err_not_saved,
        "Open the main profile to share with all profiles." to R.string.sharing_err_main_profile_share,
        "The profile changed. Try again." to R.string.sharing_err_profile_changed,
        "Open the main profile to copy settings." to R.string.sharing_err_main_profile_copy,
        COPIED to R.string.sharing_msg_copied,
        "The source profile is no longer available. Choose it again." to R.string.sharing_err_source_gone,
        "The account changed. Review the copy again." to R.string.sharing_err_review_again,
        "Sharing choices changed. Review the copy again." to R.string.sharing_err_review_again,
        "The source settings changed. Review the copy again." to R.string.sharing_err_review_again,
        "Destination settings changed. Review the copy again." to R.string.sharing_err_review_again,
        "The account changed during the copy." to R.string.sharing_err_changed_during_copy,
        "The account or profile changed during the copy." to R.string.sharing_err_changed_during_copy,
        "A destination profile was removed. Choose the destinations again." to R.string.sharing_err_dest_removed,
        "A profile changed. Review the copy again." to R.string.sharing_err_profile_changed_review,
        "A destination profile was removed." to R.string.sharing_err_dest_profile_removed,
        "Playback settings backup could not be restored. Check its settings." to R.string.sharing_err_playback_backup_restore,
        "Settings are being restored or copied. Try again." to R.string.sharing_err_busy,
        "Sharing choices changed. Try again." to R.string.sharing_err_try_again,
        "The sharing choices could not be saved on this device." to R.string.sharing_err_not_saved_device,
    )
    const val COPIED = "Settings copied. Other settings and watch history were kept."
    fun of(message: String): Int = known[message] ?: R.string.sharing_err_not_saved

    /** The Setup Sync switch a setting follows until it gets its own choice. */
    fun partOf(field: SharingField): SyncPart? = SharingTransfer.legacyWire(field)?.let { SyncParts.partOf(it) }
}

/** Asks the Settings screen to open Profiles & Sync (from the profile screen or Live TV settings). */
internal object SharingLaunch {
    enum class Mode { SYNC, COPY }
    /** Profile to copy to, when Copy settings is opened from a profile. */
    @Volatile var copyTarget: Int? = null
    val pending = kotlinx.coroutines.flow.MutableStateFlow<Mode?>(null)
}
