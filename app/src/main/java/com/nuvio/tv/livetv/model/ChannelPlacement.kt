package com.nuvio.tv.livetv.model

/**
 * A channel's spot in a group, as its own behind-the-scenes tag.
 *
 * A playlist channel's own tag (its [LiveChannel.key]) is "playlist|guide id|name" from one
 * line of the playlist, so it can never contain a line break. A copy of that channel in
 * another group gets the tag "<original tag>\ncopy:<group id>": the same copy in the same
 * group always gets the same tag, copies in different groups get different tags, and the
 * original can always be found again by taking the part before the line break. The channel
 * in its own playlist group keeps the plain original tag, so anyone with no copies sees no
 * change at all.
 *
 * Hide, favorites, ordering and per-channel edits (rename, number, logo, guide) are saved
 * against the spot's tag, so they apply to one spot at a time. Anything about the stream
 * itself (listings, playback, recordings, reminders, audio/caption choices) resolves back
 * to the original tag with [baseKeyOf].
 */
object ChannelPlacement {
    private const val MARK = "\ncopy:"

    /** The tag for [baseKey]'s spot in [groupId] (a playlist group or one of your own groups). */
    fun keyFor(baseKey: String, groupId: String): String = baseKeyOf(baseKey) + MARK + groupId

    /** True for a copy's tag (never for a playlist channel's own tag). */
    fun isPlacement(key: String): Boolean {
        val at = key.indexOf('\n')
        return at > 0 && key.startsWith("copy:", at + 1)
    }

    /** The original channel's tag: [key] itself when it isn't a copy's tag. */
    fun baseKeyOf(key: String): String = if (isPlacement(key)) key.substringBefore('\n') else key

    /** The group a copy's tag belongs to, or null for an original channel's tag. */
    fun groupOf(key: String): String? = if (isPlacement(key)) key.substringAfter(MARK) else null
}

/**
 * [base] as it shows in the spot [placementKey] names: the copy's own rename, number and
 * picked logo when it has them, the original's otherwise (which is how copies showed before
 * they had tags of their own). The playlist group stays the channel's own, as before.
 */
fun placedChannel(base: LiveChannel, placementKey: String, user: LiveUserState): LiveChannel {
    if (placementKey == base.key) return base
    val pickedLogo = user.channelLogos[placementKey]
    return base.copy(
        key = placementKey,
        name = user.channelNames[placementKey] ?: base.name,
        number = user.channelNumbers[placementKey] ?: base.number,
        logo = pickedLogo ?: base.logo,
        logoBackup = if (pickedLogo != null) base.logo?.takeIf { it.isNotBlank() } ?: base.logoBackup
            else base.logoBackup
    )
}
