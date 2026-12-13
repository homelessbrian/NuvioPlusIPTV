package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.data.PlaylistAccountKey
import com.nuvio.tv.livetv.data.PlaylistConnectionUsage
import com.nuvio.tv.livetv.data.playlistAccountKey
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.yield

/** Look up capacity only for requested checks while a live preview holds a provider slot. */
internal class SportsProbeAccounts(
    private val scope: CoroutineScope,
    private val readUsage: suspend (PlaylistSource) -> PlaylistConnectionUsage?,
    private val isProbeRunning: () -> Boolean,
    private val onUsageChanged: () -> Unit,
) {
    private class AccountRead {
        var usage: PlaylistConnectionUsage? = null
        var job: Job? = null
        var received = false
        var expired = false
        var canRefresh = false
        var nextFullDelayMs = FIRST_FULL_RETRY_MS
    }

    private val reads = mutableMapOf<PlaylistAccountKey, AccountRead>()
    private val requests = Semaphore(2)

    fun holdReason(source: PlaylistSource?, playingSource: PlaylistSource?): String? {
        val account = source?.playlistAccountKey() ?: return SPORTS_PROBE_ACCOUNT_UNKNOWN
        val playingAccount = playingSource?.playlistAccountKey() ?: return SPORTS_PROBE_ACCOUNT_UNKNOWN
        val localConnection = account == playingAccount
        val previous = reads[account]
        // A provider may count the running probe as a connection. Refresh after it has
        // closed, before the queue opens another stream.
        val read = if (previous == null || (previous.expired && !isProbeRunning())) {
            readAccount(account, source, localConnection, previous?.nextFullDelayMs ?: FIRST_FULL_RETRY_MS)
        } else previous
        val usage = read.usage ?: return if (read.received) SPORTS_PROBE_ACCOUNT_UNKNOWN else SPORTS_PROBE_ACCOUNT_WAITING
        // The provider count usually includes our preview. Count it once, even if the provider
        // hasn't registered it yet.
        val active = if (localConnection) maxOf(1, usage.activeConnections) else usage.activeConnections
        return SPORTS_PROBE_ACCOUNT_BUSY.takeIf { active >= usage.maxConnections }
    }

    private fun readAccount(
        account: PlaylistAccountKey,
        source: PlaylistSource,
        localConnection: Boolean,
        fullDelayMs: Long,
    ): AccountRead {
        val read = AccountRead()
        reads.put(account, read)?.job?.cancel()
        read.job = scope.launch {
            yield() // A cached or test response must not re-enter the queue's result calculation.
            val usage = try {
                requests.withPermit { readUsage(source) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (reads[account] !== read) return@launch
            read.received = true
            read.usage = usage
            onUsageChanged()
            // A one-slot account stays busy until the local preview closes.
            if (localConnection && usage?.maxConnections == 1) return@launch
            val full = usage != null && usage.activeConnections >= usage.maxConnections
            val interval = if (full) fullDelayMs else REFRESH_MS
            if (full) read.nextFullDelayMs = (fullDelayMs * 2).coerceAtMost(REFRESH_MS)
            delay(MANUAL_REFRESH_MS)
            read.canRefresh = full || usage == null
            delay(interval - MANUAL_REFRESH_MS)
            if (reads[account] === read) {
                read.expired = true
                if (!isProbeRunning()) onUsageChanged()
            }
        }
        return read
    }

    /** Recheck account metadata only. The queue still requires a free slot to open a stream. */
    fun refreshHeld() {
        reads.values.forEach { if (it.canRefresh) it.expired = true }
    }

    fun reset() {
        reads.values.forEach { it.job?.cancel() }
        reads.clear()
    }

    private companion object {
        const val MANUAL_REFRESH_MS = 2_000L
        const val FIRST_FULL_RETRY_MS = 5_000L
        const val REFRESH_MS = 45_000L
    }
}

internal const val SPORTS_PROBE_ACCOUNT_WAITING = "Waiting for connection status"
internal const val SPORTS_PROBE_ACCOUNT_UNKNOWN = "Connection status unavailable"
