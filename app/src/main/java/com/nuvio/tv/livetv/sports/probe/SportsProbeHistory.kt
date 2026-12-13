package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.vpn.android.VpnPlaybackProtection
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared by Sports pages for this app process. Nothing from a check is written to disk. */
@Singleton
class SportsProbeHistory @Inject constructor() {
    internal val cache = SportsProbeCache(
        VpnPlaybackProtection::settingsRevision,
        VpnPlaybackProtection::networkRecoveryRevision,
    )

    internal fun recordBackup(profileId: Int, channel: LiveChannel) {
        cache.recordBackup(SportsProbeCache.key(profileId, channel), System.currentTimeMillis())
    }
}

internal class SportsProbeCache(
    private val settingsRevision: () -> Long = { 0L },
    private val networkRevision: () -> Long = { 0L },
) {
    private data class Entry(val result: SportsProbeResult, val savedAt: Long)

    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX_ENTRIES
    }
    private val _backupSwitches = MutableStateFlow(0L)
    val backupSwitches = _backupSwitches.asStateFlow()
    private var cachedSettingsRevision = settingsRevision()
    private var cachedNetworkRevision = networkRevision()

    @Synchronized
    fun find(key: String, now: Long): SportsProbeResult? {
        val settings = settingsRevision()
        val network = networkRevision()
        // A check over one route says nothing about whether the same feed will work after
        // changing VPN mode/profile or after a failed tunnel recovers.
        if (settings != cachedSettingsRevision || network != cachedNetworkRevision) {
            entries.clear()
            cachedSettingsRevision = settings
            cachedNetworkRevision = network
        }
        val entry = entries[key] ?: return null
        if (now - entry.savedAt in 0 until RETENTION_MS) return entry.result
        entries.remove(key)
        return null
    }

    @Synchronized
    fun remember(key: String, result: SportsProbeResult, now: Long, refreshAge: Boolean = false): SportsProbeResult {
        if (result.status !in COMPLETED) return result
        val old = find(key, now)
        // A stream check cannot overturn a playback failure. A new rendered playback can.
        if (old?.failedOver == true && !result.playbackVerified) return old
        val saved = if (result.playbackVerified) result.copy(playbackVerified = false, detail = null) else result
        // Playback state can emit repeatedly. Only new evidence starts a new retention window.
        if (!refreshAge && old != null && old.copy(checkedAtMs = saved.checkedAtMs) == saved) return old
        entries[key] = Entry(saved, now)
        return saved
    }

    @Synchronized
    fun recordBackup(key: String, now: Long) {
        val previous = find(key, now) ?: SportsProbeResult(SportsProbeStatus.UNAVAILABLE)
        val failed = previous.copy(status = SportsProbeStatus.UNAVAILABLE, checkedAtMs = now,
            detail = "Used backup", playbackVerified = false, failedOver = true)
        entries[key] = Entry(failed, now)
        _backupSwitches.value += 1
    }

    companion object {
        const val RETENTION_MS = 60 * 60_000L
        private const val MAX_ENTRIES = 128
        private val COMPLETED = setOf(SportsProbeStatus.WORKING, SportsProbeStatus.UNAVAILABLE,
            SportsProbeStatus.UNVERIFIED, SportsProbeStatus.PROTECTED)

        /** Keep the cache key small. Guide names, logos, and ordering do not change a stream. */
        fun key(profileId: Int, channel: LiveChannel): String {
            val transport = buildString {
                fun field(value: String?) {
                    if (value == null) append("-1:") else append(value.length).append(':').append(value)
                }
                fun headers(values: Map<String, String>) {
                    field(values.size.toString())
                    values.toSortedMap().forEach { (name, value) ->
                        field(name)
                        field(value)
                    }
                }
                field(profileId.toString())
                field(channel.key)
                field(channel.sourceId)
                field(channel.url)
                // The gateway supplies Stalker request headers from its session. A playback
                // channel can contain those resolved headers while the listed source does not.
                if (channel.stalkerRef == null) headers(channel.headers)
                field(channel.stalkerRef?.encode())
                val drm = channel.drm
                field(drm?.scheme)
                if (drm != null) {
                    field(drm.license)
                    field(drm.manifestType)
                    headers(drm.licenseHeaders)
                }
            }
            return MessageDigest.getInstance("SHA-256").digest(transport.toByteArray()).toHexString()
        }
    }
}
