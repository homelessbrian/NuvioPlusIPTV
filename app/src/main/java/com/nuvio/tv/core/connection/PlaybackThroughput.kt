package com.nuvio.tv.core.connection

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong

/**
 * Player-facing side of connection-speed learning. Attaches [networkByteCounter] to ExoPlayer
 * HTTP data source factories and accepts [onExoTick] / [onMpvTick] from the player progress loop.
 */
internal object PlaybackThroughput {
    private val networkBytes = AtomicLong()
    private var sampler: PlaybackThroughputSampler? = null
    private var samplerUrl: String? = null

    @OptIn(UnstableApi::class)
    val networkByteCounter: TransferListener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onBytesTransferred(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int,
        ) {
            if (isNetwork) networkBytes.addAndGet(bytesTransferred.toLong())
        }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }

    @OptIn(UnstableApi::class)
    fun countingNetworkBytes(factory: DataSource.Factory): DataSource.Factory =
        DataSource.Factory { factory.createDataSource().apply { addTransferListener(networkByteCounter) } }

    fun onExoTick(context: Context, streamUrl: String?, isLoading: Boolean, isLive: Boolean) {
        if (isLive) return
        samplerFor(context, streamUrl ?: return).onBytesTick(networkBytes.getAndSet(0L), isLoading)
    }

    fun onMpvTick(context: Context, streamUrl: String?, bytesPerSecond: Long, isFetching: Boolean, isLive: Boolean) {
        if (isLive) return
        samplerFor(context, streamUrl ?: return).onRateTick(bytesPerSecond, isFetching)
    }

    fun finish() {
        sampler?.finish()
        sampler = null
        samplerUrl = null
    }

    private fun samplerFor(context: Context, streamUrl: String): PlaybackThroughputSampler {
        sampler?.takeIf { samplerUrl == streamUrl }?.let { return it }
        finish()
        networkBytes.set(0L)
        val appContext = context.applicationContext
        ConnectionSpeedEstimator.ensureLoaded(appContext)
        return PlaybackThroughputSampler(streamUrl) { network, mbps ->
            ConnectionSpeedEstimator.record(appContext, network, mbps)
        }.also {
            sampler = it
            samplerUrl = streamUrl
        }
    }
}
