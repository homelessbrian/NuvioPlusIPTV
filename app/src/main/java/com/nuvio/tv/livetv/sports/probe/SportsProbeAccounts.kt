package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.data.PlaylistAccountKey
import com.nuvio.tv.livetv.data.PlaylistConnectionUsage
import com.nuvio.tv.livetv.data.playlistAccountKey
import com.nuvio.tv.livetv.model.PlaylistSource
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
    private val onUsageChanged: () -> Unit,
) {
    private class AccountRead {
        var usage: PlaylistConnectionUsage? = null
        var job: Job? = null
    }

    private val reads = mutableMapOf<PlaylistAccountKey, AccountRead>()
    private val requests = Semaphore(2)

    fun holdReason(source: PlaylistSource?, playingSource: PlaylistSource?): String? {
        val account = source?.playlistAccountKey() ?: return SPORTS_PROBE_ACCOUNT_WAITING
        val playingAccount = playingSource?.playlistAccountKey() ?: return SPORTS_PROBE_ACCOUNT_WAITING
        val localConnection = account == playingAccount
        val read = reads[account] ?: readAccount(account, source, localConnection)
        val usage = read.usage ?: return SPORTS_PROBE_ACCOUNT_WAITING
        // The provider count usually includes our preview. Count it once, even if the provider
        // hasn't registered it yet.
        val active = if (localConnection) maxOf(1, usage.activeConnections) else usage.activeConnections
        return SPORTS_PROBE_ACCOUNT_BUSY.takeIf { active >= usage.maxConnections }
    }

    private fun readAccount(account: PlaylistAccountKey, source: PlaylistSource, localConnection: Boolean): AccountRead {
        val read = AccountRead()
        reads[account] = read
        read.job = scope.launch {
            yield() // A cached or test response must not re-enter the queue's result calculation.
            val usage = requests.withPermit { readUsage(source) }
            if (reads[account] !== read) return@launch
            read.usage = usage
            onUsageChanged()
            // A one-slot account stays busy until the local preview closes.
            if (localConnection && usage?.maxConnections == 1) return@launch
            delay(REFRESH_MS)
            if (reads[account] === read) {
                reads.remove(account)
                onUsageChanged()
            }
        }
        return read
    }

    fun reset() {
        reads.values.forEach { it.job?.cancel() }
        reads.clear()
    }

    private companion object {
        const val REFRESH_MS = 45_000L
    }
}

internal const val SPORTS_PROBE_ACCOUNT_WAITING = "Waiting for connection status"
