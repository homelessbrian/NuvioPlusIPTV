package com.nuvio.tv.livetv.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * How fast add-on servers are asked for lists and guides ([AddonChannels]). A server is asked at
 * a normal speed, and slower only once it says it's being asked too often. A big list can take hundreds of requests (AIOStreams gives 100 channels at a time), so
 * one slow speed for everybody made adding it take half an hour.
 */
internal class AddonPacing(private val now: () -> Long = System::currentTimeMillis) {
    private class Speed(val requests: Int, val windowMs: Long)
    private class Host {
        val gate = Mutex()
        /** When the requests of the last minute were sent. Guarded by itself. */
        val sent = ArrayDeque<Long>()
        @Volatile var holdUntil = 0L
        var step = 0
        var slowedAt = 0L
    }

    private val hosts = ConcurrentHashMap<String, Host>()
    private fun host(name: String) = hosts.getOrPut(name) { Host() }

    private fun note(h: Host, at: Long) = synchronized(h.sent) {
        h.sent.addLast(at)
        while (h.sent.isNotEmpty() && at - h.sent.first() >= MINUTE_MS) h.sent.removeFirst()
    }

    /** A request that doesn't wait (tuning a channel): counted, so background ones leave it room. */
    fun sendNow(name: String): Long = now().also { note(host(name), it) }

    /**
     * Waits until a background request may be sent to [name], counts it and returns when it was
     * sent. Add-ons on this TV or the home network wait only after saying "too often".
     */
    suspend fun await(name: String): Long {
        val h = host(name)
        h.gate.withLock {
            while (true) {
                coroutineContext.ensureActive()
                val at = now()
                if (h.holdUntil > at) { delay(h.holdUntil - at); continue }
                if (isLocal(name)) return at
                val speed = speedOf(h, at)
                val wait = synchronized(h.sent) {
                    val recent = h.sent.filter { at - it < speed.windowMs }
                    if (recent.size < speed.requests) 0L
                    else recent[recent.size - speed.requests] + speed.windowMs - at + 50
                }
                if (wait <= 0) { note(h, at); return at }
                delay(wait)
            }
        }
    }

    /**
     * [name] said "too many requests" to the request sent at [sentAt]: nothing more is sent for a
     * while, and then more slowly. [attempt] counts this request's refusals (from 1); returns the
     * pause in ms. Requests already on their way when it slowed down don't slow it down again.
     */
    fun tooOften(name: String, sentAt: Long, retryAfterSec: Long?, attempt: Int): Long {
        val h = host(name)
        val at = now()
        val backoff = BACKOFF_SEC[(attempt - 1).coerceIn(0, BACKOFF_SEC.lastIndex)]
        val wait = maxOf(retryAfterSec ?: 0L, backoff).coerceAtMost(60L) * 1000L
        synchronized(h) {
            h.holdUntil = maxOf(h.holdUntil, at + wait)
            if (h.slowedAt == 0L || sentAt > h.slowedAt) {
                h.step = (h.step + 1).coerceAtMost(SPEEDS.lastIndex)
                h.slowedAt = at
            }
        }
        return wait
    }

    private fun speedOf(h: Host, at: Long): Speed = synchronized(h) {
        if (h.step > 0 && at - h.slowedAt > FORGET_MS) { h.step = 0; h.slowedAt = 0L }
        SPEEDS[h.step]
    }

    /** An add-on on this TV or the home network (CNCVerse Bridge…): asked as fast as it answers. */
    private fun isLocal(host: String): Boolean =
        host == "localhost" || host == "::1" || host.startsWith("127.") || host.startsWith("10.") ||
            host.startsWith("192.168.") || Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) || host.endsWith(".local")

    companion object {
        private const val MINUTE_MS = 60_000L
        /** A server that hasn't complained for this long is asked at the normal speed again. */
        private const val FORGET_MS = 10 * MINUTE_MS
        /**
         * Normal speed first (AIOStreams allows 30 list requests in 5 seconds unless its host
         * set it lower), then one step slower each time the server says "too often", down to 12
         * a minute.
         */
        private val SPEEDS = listOf(Speed(20, 5_000L), Speed(10, 5_000L), Speed(5, 5_000L), Speed(12, MINUTE_MS))
        /** Pauses after the 1st, 2nd… refusal of one request, when the server asks for no longer one. */
        private val BACKOFF_SEC = longArrayOf(5, 10, 20, 40, 60, 60)
    }
}
