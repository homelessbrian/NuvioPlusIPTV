package com.nuvio.tv.openings

internal object OlafNative {
    val isLoaded = runCatching { System.loadLibrary("nuvio_openings") }.isSuccess

    external fun newPrint(): Long
    external fun freePrint(print: Long)
    external fun hear(print: Long, samples: FloatArray, offset: Int, count: Int): Boolean
    external fun cut(print: Long, from: Double, seconds: Double, thinning: Int): ByteArray?
    external fun join(prints: Array<ByteArray>, starts: DoubleArray, seconds: Double): ByteArray?

    external fun newFinder(): Long
    external fun freeFinder(finder: Long)
    external fun add(finder: Long, sound: Int, start: Double, print: ByteArray): Boolean
    external fun jump(finder: Long)
    external fun look(finder: Long, print: Long, from: Double, seconds: Double, found: DoubleArray): Int
}

/** Olaf's fingerprints. Nuvio for Apple TV makes the same ones. */
object Olaf {
    const val SAMPLE_RATE = 16_000

    /** Every second point is enough to keep, and half as much to send. */
    internal const val THINNING = 2

    val isAvailable: Boolean get() = OlafNative.isLoaded

    /**
     * One fingerprint of [seconds] out of parts, each with the time it begins at. What is before the
     * beginning or past the end is left out. Null when nothing is left.
     */
    fun join(parts: List<Pair<Double, ByteArray>>, seconds: Double): ByteArray? =
        if (parts.isEmpty() || !isAvailable) null
        else OlafNative.join(Array(parts.size) { parts[it].second }, DoubleArray(parts.size) { parts[it].first }, seconds)
}

/** The fingerprint of a sound while it is being heard. Not thread-safe. */
class OlafPrint private constructor(internal var handle: Long) : AutoCloseable {
    /** Samples at [Olaf.SAMPLE_RATE], one channel. False when it can't go on; what it has is still good. */
    fun hear(samples: FloatArray, offset: Int, count: Int): Boolean = handle != 0L && OlafNative.hear(handle, samples, offset, count)

    /** Of [seconds] from [from] on. Null when nothing is there. */
    fun cut(from: Double, seconds: Double): ByteArray? = if (handle == 0L) null else OlafNative.cut(handle, from, seconds, Olaf.THINNING)

    override fun close() {
        if (handle != 0L) OlafNative.freePrint(handle)
        handle = 0L
    }

    companion object {
        /** Null when the library is missing. */
        fun create(): OlafPrint? = if (Olaf.isAvailable) OlafNative.newPrint().takeIf { it != 0L }?.let(::OlafPrint) else null
    }
}

/** Tells where a few seconds sound like the sounds it knows. Not thread-safe. */
class OlafFinder private constructor(private var handle: Long) : AutoCloseable {
    /** @property time in the [sound] that sounds like the first moment of what was looked for. */
    data class Hit(val sound: Int, val time: Double)

    private val found = DoubleArray(2 * 64)

    /** A piece of the [sound] that begins [start] seconds into it. False when it is no fingerprint. */
    fun add(sound: Int, start: Double, print: ByteArray): Boolean = handle != 0L && OlafNative.add(handle, sound, start, print)

    /** What comes next doesn't follow what was looked for before. */
    fun jump() {
        if (handle != 0L) OlafNative.jump(handle)
    }

    /** Looks for [seconds] of [heard] from [from] on. One call after another has to go on in time, or [jump]. */
    fun look(heard: OlafPrint, from: Double, seconds: Double): List<Hit> {
        if (handle == 0L || heard.handle == 0L) return emptyList()
        return List(OlafNative.look(handle, heard.handle, from, seconds, found)) { Hit(found[2 * it].toInt(), found[2 * it + 1]) }
    }

    override fun close() {
        if (handle != 0L) OlafNative.freeFinder(handle)
        handle = 0L
    }

    companion object {
        /** Null when the library is missing. */
        fun create(): OlafFinder? = if (Olaf.isAvailable) OlafNative.newFinder().takeIf { it != 0L }?.let(::OlafFinder) else null
    }
}
