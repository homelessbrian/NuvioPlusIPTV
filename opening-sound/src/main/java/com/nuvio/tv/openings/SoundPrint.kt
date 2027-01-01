package com.nuvio.tv.openings

internal object SoundNative {
    val isLoaded = runCatching { System.loadLibrary("nuvio_openings") }.isSuccess

    external fun newPrint(): Long
    external fun freePrint(print: Long)
    external fun hear(print: Long, samples: FloatArray, offset: Int, count: Int): Boolean
    external fun cut(print: Long, from: Double, seconds: Double): ByteArray?

    external fun newFinder(): Long
    external fun freeFinder(finder: Long)
    external fun add(finder: Long, sound: Int, start: Double, print: ByteArray): Boolean
    external fun jump(finder: Long)
    external fun look(finder: Long, print: Long, from: Double, seconds: Double, found: DoubleArray): Int
}

/** Fingerprints of a sound, by its loudest places. Nuvio for Apple TV reads them, and they can be compared with its. */
object SoundPrints {
    const val SAMPLE_RATE = 16_000

    val isAvailable: Boolean get() = SoundNative.isLoaded
}

/** The fingerprint of a sound while it is being heard. Not thread-safe. */
class SoundPrint private constructor(internal var handle: Long) : AutoCloseable {
    /** Samples at [SoundPrints.SAMPLE_RATE], one channel. False when it can't go on; what it has is still good. */
    fun hear(samples: FloatArray, offset: Int, count: Int): Boolean = handle != 0L && SoundNative.hear(handle, samples, offset, count)

    /** Of [seconds] from [from] on. Null when nothing is there. */
    fun cut(from: Double, seconds: Double): ByteArray? = if (handle == 0L) null else SoundNative.cut(handle, from, seconds)

    override fun close() {
        if (handle != 0L) SoundNative.freePrint(handle)
        handle = 0L
    }

    companion object {
        /** Null when the library is missing. */
        fun create(): SoundPrint? = if (SoundPrints.isAvailable) SoundNative.newPrint().takeIf { it != 0L }?.let(::SoundPrint) else null
    }
}

/** Tells where a few seconds sound like the sounds it knows. Not thread-safe. */
class SoundFinder private constructor(private var handle: Long) : AutoCloseable {
    /** @property time in the [sound] that sounds like the first moment of what was looked for. */
    data class Hit(val sound: Int, val time: Double)

    private val found = DoubleArray(2 * 64)

    /** A piece of the [sound] that begins [start] seconds into it. False when it is no fingerprint. */
    fun add(sound: Int, start: Double, print: ByteArray): Boolean = handle != 0L && SoundNative.add(handle, sound, start, print)

    /** What comes next doesn't follow what was looked for before. */
    fun jump() {
        if (handle != 0L) SoundNative.jump(handle)
    }

    /** Looks for [seconds] of [heard] from [from] on. One call after another has to go on in time, or [jump]. */
    fun look(heard: SoundPrint, from: Double, seconds: Double): List<Hit> {
        if (handle == 0L || heard.handle == 0L) return emptyList()
        return List(SoundNative.look(handle, heard.handle, from, seconds, found)) { Hit(found[2 * it].toInt(), found[2 * it + 1]) }
    }

    override fun close() {
        if (handle != 0L) SoundNative.freeFinder(handle)
        handle = 0L
    }

    companion object {
        /** Null when the library is missing. */
        fun create(): SoundFinder? = if (SoundPrints.isAvailable) SoundNative.newFinder().takeIf { it != 0L }?.let(::SoundFinder) else null
    }
}
