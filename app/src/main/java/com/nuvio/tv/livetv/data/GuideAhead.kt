package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream

/**
 * The next guide file, read on its own thread while the current one is still being stored (the
 * database takes one writer, so only the reading can happen early). What the parser reports is
 * written to [spool] in order, and [replay] reports it again exactly as parsing the file would.
 *
 * Which channels the matching wants isn't known yet, so more than that is kept ([keep]) and
 * [replay] drops what turns out not to be wanted.
 */
internal class GuideAhead private constructor(private val spool: File) {
    private lateinit var thread: Thread
    @Volatile private var cancelled = false
    @Volatile private var complete = false

    /** Why the early read didn't finish, for the report. */
    @Volatile var failure: String? = null
        private set

    private class Stop : RuntimeException(null, null, false, false)

    /** Waits for the early read to end. False: there is nothing to replay, so read the file. */
    fun await(): Boolean {
        thread.join()
        return complete && spool.isFile
    }

    /** Stops the read and removes its file. Safe to call more than once. */
    fun discard() {
        cancelled = true
        thread.join()
        spool.delete()
    }

    /** The calls [XmltvParser.parse] would have made for this file, in the same order. */
    fun replay(
        keepUnlisted: (String) -> Boolean,
        onPrograms: (String, List<EpgProgram>) -> Unit,
        selectLater: (XmltvChannel) -> Boolean,
        selectChannels: (Map<String, XmltvChannel>) -> Set<String>?,
    ): XmltvResult = DataInputStream(spool.inputStream().buffered(BUFFER)).use { input ->
        var wanted: Set<String>? = null
        val wantedLater = HashSet<String>()
        val unlisted = HashMap<String, Boolean>()
        // A channel's run is handed over whole, even where a channel dropped here split it in the file.
        var runId: String? = null
        var run = ArrayList<EpgProgram>()
        fun flush() {
            val id = runId ?: return
            for (i in 1 until run.size) if (run[i - 1].startMs > run[i].startMs) { run.sortBy { it.startMs }; break }
            onPrograms(id, run)
            run = ArrayList()
            runId = null
        }
        while (true) {
            when (input.readByte().toInt()) {
                SELECT -> {
                    val channels = LinkedHashMap<String, XmltvChannel>()
                    repeat(input.readInt()) { input.readChannel().let { channels[it.id] = it } }
                    wanted = selectChannels(channels)
                }
                LATER -> input.readChannel().let { if (selectLater(it)) wantedLater += it.id }
                SHOWS -> {
                    val id = input.readText()!!
                    val count = input.readInt()
                    val chosen = wanted
                    val keep = if (chosen != null) id in chosen || id in wantedLater
                        else unlisted.getOrPut(id) { keepUnlisted(id) }
                    if (keep && runId != id) { flush(); runId = id }
                    repeat(count) { input.readShow().let { if (keep) run.add(it) } }
                }
                END -> break
                else -> error("Unreadable guide spool")
            }
        }
        flush()
        val channels = LinkedHashMap<String, XmltvChannel>()
        repeat(input.readInt()) { input.readChannel().let { channels[it.id] = it } }
        val ids = HashSet<String>()
        repeat(input.readInt()) { ids += input.readText()!! }
        XmltvResult(channels, emptyMap(), input.readText(), ids)
    }

    companion object {
        private const val SELECT = 1
        private const val LATER = 2
        private const val SHOWS = 3
        private const val END = 4
        private const val BUFFER = 64 * 1024

        /**
         * Starts reading. [keepChannel] and [keepUnlisted] must keep at least what the matching
         * will want; they run on the new thread. [mayContinue] is asked between channels.
         */
        fun start(
            spool: File,
            open: () -> InputStream,
            windowStartMs: Long,
            windowEndMs: Long,
            keepChannel: (XmltvChannel) -> Boolean,
            keepUnlisted: (String) -> Boolean,
            mayContinue: () -> Boolean,
        ): GuideAhead {
            val ahead = GuideAhead(spool)
            val priority = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()
            ahead.thread = Thread({
                priority?.let { runCatching { android.os.Process.setThreadPriority(GuideOverlap.helperPriority(it)) } }
                ahead.read(open, windowStartMs, windowEndMs, keepChannel, keepUnlisted, mayContinue)
            }, "nuvio-guide-ahead")
            ahead.thread.start()
            return ahead
        }
    }

    private fun read(
        open: () -> InputStream,
        windowStartMs: Long,
        windowEndMs: Long,
        keepChannel: (XmltvChannel) -> Boolean,
        keepUnlisted: (String) -> Boolean,
        mayContinue: () -> Boolean,
    ) {
        fun check() { if (cancelled || !mayContinue()) throw Stop() }
        try {
            spool.parentFile?.mkdirs()
            DataOutputStream(spool.outputStream().buffered(BUFFER)).use { out ->
                val result = open().use { input ->
                    check()
                    XmltvParser.parse(
                        input, windowStartMs, windowEndMs,
                        keepUnlisted = keepUnlisted,
                        onPrograms = { id, shows ->
                            check()
                            out.writeByte(SHOWS)
                            out.writeText(id)
                            out.writeInt(shows.size)
                            shows.forEach { out.writeShow(it) }
                        },
                        selectLater = { channel ->
                            out.writeByte(LATER)
                            out.writeChannel(channel)
                            keepChannel(channel)
                        },
                        selectChannels = { channels ->
                            out.writeByte(SELECT)
                            out.writeInt(channels.size)
                            channels.values.forEach { out.writeChannel(it) }
                            if (channels.isEmpty()) null
                            else channels.values.filter(keepChannel).mapTo(HashSet()) { it.id }
                        },
                    )
                }
                out.writeByte(END)
                out.writeInt(result.channels.size)
                result.channels.values.forEach { out.writeChannel(it) }
                out.writeInt(result.programChannelIds.size)
                result.programChannelIds.forEach { out.writeText(it) }
                out.writeText(result.error)
            }
            complete = !cancelled
        } catch (t: Throwable) {
            // Storage full, out of memory, playback started: the file is read the usual way later.
            failure = if (t is Stop) "stopped" else t.javaClass.simpleName
        } finally {
            if (!complete) spool.delete()
        }
    }
}

private fun DataOutputStream.writeText(text: String?) {
    if (text == null) { writeInt(-1); return }
    val bytes = text.toByteArray(Charsets.UTF_8)
    writeInt(bytes.size)
    write(bytes)
}

private fun DataInputStream.readText(): String? {
    val size = readInt()
    if (size < 0) return null
    val bytes = ByteArray(size)
    readFully(bytes)
    return String(bytes, Charsets.UTF_8)
}

private fun DataOutputStream.writeTexts(texts: List<String>) {
    writeInt(texts.size)
    texts.forEach { writeText(it) }
}

private fun DataInputStream.readTexts(): List<String> {
    val size = readInt()
    return if (size == 0) emptyList() else List(size) { readText()!! }
}

private fun DataOutputStream.writeChannel(channel: XmltvChannel) {
    writeText(channel.id)
    writeTexts(channel.displayNames)
    writeText(channel.icon)
}

private fun DataInputStream.readChannel() = XmltvChannel(readText()!!, readTexts(), readText())

private fun DataOutputStream.writeShow(show: EpgProgram) {
    writeLong(show.startMs)
    writeLong(show.stopMs)
    writeText(show.title)
    writeText(show.description)
    writeText(show.category)
    writeText(show.episode)
    writeText(show.icon)
    writeInt(show.year ?: Int.MIN_VALUE)
    writeTexts(show.people)
    writeText(show.providerProgramId)
    writeText(show.providerSourceIdentity)
    writeText(show.englishTitle)
    writeBoolean(show.onlyNonEnglishTitles)
}

private fun DataInputStream.readShow() = EpgProgram(
    startMs = readLong(),
    stopMs = readLong(),
    title = readText()!!,
    description = readText(),
    category = readText(),
    episode = readText(),
    icon = readText(),
    year = readInt().takeIf { it != Int.MIN_VALUE },
    people = readTexts(),
    providerProgramId = readText(),
    providerSourceIdentity = readText(),
    englishTitle = readText(),
    onlyNonEnglishTitles = readBoolean(),
)
