package com.nuvio.tv.livetv.data

import com.nuvio.stalker.StalkerStreamRef
import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.DrmInfo
import com.nuvio.tv.livetv.model.LiveChannel
import java.io.BufferedInputStream
import java.io.DataInput
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.Channels
import java.util.UUID

/** Optional trailer of the existing lineup file. Older readers stop before the trailer. */
internal object SavedChannelIndex {
    private const val MAGIC = 0x4e5556494f475231L
    private const val FOOTER_BYTES = 28L
    private const val RUN_BYTES = 8L
    // Very large groups still use the small, already prepared soft-launch snapshot.
    private const val GROUP_READ_LIMIT = 1_200

    data class Group(val id: String, val generation: String, val rows: List<LiveChannel>)

    private class Run(val offset: Int, var rows: Int = 1)

    class Builder {
        private val groups = LinkedHashMap<Int, ArrayList<Run>>()
        private var previousGroup = -1

        fun record(group: Int, offset: Int) {
            val runs = groups.getOrPut(group) { ArrayList() }
            if (group == previousGroup) runs.last().rows++ else runs.add(Run(offset))
            previousGroup = group
        }

        fun write(out: DataOutputStream) {
            val start = out.size()
            if (groups.isEmpty() || start == Int.MAX_VALUE) return
            val generation = UUID.randomUUID()
            out.writeInt(groups.size)
            groups.forEach { (group, runs) ->
                out.writeInt(group)
                out.writeInt(runs.size)
                for (run in runs) {
                    out.writeInt(run.offset)
                    out.writeInt(run.rows)
                }
            }
            out.writeLong(MAGIC)
            out.writeInt(start)
            out.writeLong(generation.mostSignificantBits)
            out.writeLong(generation.leastSignificantBits)
        }
    }

    fun readGroup(file: File, groupId: String, generation: String? = null): Group? = runCatching {
        RandomAccessFile(file, "r").use { input ->
            val footer = input.length() - FOOTER_BYTES
            if (footer <= 0) return null
            input.seek(footer)
            if (input.readLong() != MAGIC) return null
            val indexStart = input.readInt().toLong()
            if (indexStart !in 1 until footer) return null
            val actualGeneration = UUID(input.readLong(), input.readLong()).toString()
            if (generation != null && generation != actualGeneration) return null

            input.seek(0)
            val version = input.readUTF().substringBefore('|').toInt()
            if (version != CHANNELS_CACHE_VERSION) return null
            val epgSources = input.readInt()
            require(epgSources >= 0)
            repeat(epgSources) {
                input.readUTF()
                val urls = input.readInt()
                require(urls >= 0)
                repeat(urls) { input.readUTF() }
            }
            val strings = input.readInt()
            require(strings in 0..((indexStart - input.filePointer) / 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            val table = Array(strings) { input.readUTF() }
            val group = table.indexOf(groupId)
            if (group < 0) return null
            val totalRows = input.readInt()
            val recordsStart = input.filePointer
            if (totalRows <= 0 || recordsStart >= indexStart) return null

            input.seek(indexStart)
            val groups = input.readInt()
            require(groups in 1..strings)
            repeat(groups) {
                require(input.filePointer + RUN_BYTES <= footer)
                val token = input.readInt()
                val runs = input.readInt()
                val nextGroup = input.filePointer + RUN_BYTES * runs
                require(runs in 1..totalRows && nextGroup <= footer)
                if (token != group) {
                    input.seek(nextGroup)
                    return@repeat
                }
                if (runs > GROUP_READ_LIMIT) return null
                val parts = List(runs) { Run(input.readInt(), input.readInt()) }
                var rows = 0
                var previousOffset = recordsStart - 1
                for (part in parts) {
                    require(part.offset.toLong() in (previousOffset + 1) until indexStart)
                    require(part.rows in 1..minOf(GROUP_READ_LIMIT - rows, totalRows - rows))
                    rows += part.rows
                    previousOffset = part.offset.toLong()
                }
                val channels = ArrayList<LiveChannel>(rows)
                val stream = object : BufferedInputStream(Channels.newInputStream(input.channel), 16 * 1024) {
                    fun seek(offset: Long) {
                        input.seek(offset)
                        pos = 0
                        count = 0
                        markpos = -1
                    }
                }
                val reader = DataInputStream(stream)
                for (part in parts) {
                    stream.seek(part.offset.toLong())
                    repeat(part.rows) {
                        val channel = readSavedChannel(reader, table, version)
                        require(channel.groupId == groupId)
                        channels += channel
                    }
                }
                return Group(groupId, actualGeneration, channels)
            }
            null
        }
    }.getOrNull()
}

internal const val CHANNELS_CACHE_VERSION = 10

/** Both the sequential reader and the indexed reader decode exactly the same channel records. */
internal fun readSavedChannel(
    input: DataInput, strings: Array<String>, version: Int, sharing: ChannelValueSharing? = null
): LiveChannel {
    fun shared(): String = strings[input.readInt()]
    fun opt(): String? = if (input.readBoolean()) input.readUTF() else null
    val key = input.readUTF()
    val sourceId = shared()
    val sourceName = shared()
    val name = input.readUTF()
    val tvgId = opt()
    val tvgName = opt().let { if (sharing != null) sharing.tvgName(name, it) else it }
    val logo = opt()
    val groupId = shared()
    val group = shared()
    val number = input.readInt()
    val autoNumber = input.readBoolean()
    val url = input.readUTF()
    val headerCount = input.readInt()
    val headers = if (headerCount == 0) emptyMap()
        else HashMap<String, String>(headerCount * 2).apply { repeat(headerCount) { put(shared(), input.readUTF()) } }
            .let { sharing?.headers(it) ?: it }
    val catchup = (if (input.readBoolean()) CatchupInfo(shared(), opt(), input.readInt(), input.readDouble()) else null)
        .let { if (sharing != null) sharing.catchup(it) else it }
    val drm = if (input.readBoolean()) {
        val scheme = shared()
        val license = input.readUTF()
        val lh = HashMap<String, String>().apply { repeat(input.readInt()) { put(input.readUTF(), input.readUTF()) } }
        DrmInfo(scheme, license, lh, opt())
    } else null
    val tvgShift = input.readInt()
    val stalkerRef = if (version >= 9) opt()?.let(StalkerStreamRef::decode) else null
    val guideLanguage = (if (version >= 10) opt() else null).let { if (sharing != null) it?.let(sharing::text) else it }
    return LiveChannel(key, sourceId, sourceName, name, tvgId, tvgName, logo, groupId, group, number,
        url, headers, catchup, drm, tvgShift, autoNumber, stalkerRef, guideLanguage = guideLanguage)
}

internal fun writeSavedChannel(out: DataOutputStream, c: LiveChannel, index: Map<String, Int>) {
    fun opt(value: String?) {
        out.writeBoolean(value != null)
        if (value != null) out.writeUTF(value)
    }
    out.writeUTF(c.key)
    out.writeInt(index.getValue(c.sourceId)); out.writeInt(index.getValue(c.sourceName))
    out.writeUTF(c.name)
    opt(c.tvgId); opt(c.tvgName); opt(c.logo)
    out.writeInt(index.getValue(c.groupId)); out.writeInt(index.getValue(c.group))
    out.writeInt(c.number)
    out.writeBoolean(c.autoNumber)
    out.writeUTF(c.url)
    out.writeInt(c.headers.size)
    c.headers.forEach { (k, v) -> out.writeInt(index.getValue(k)); out.writeUTF(v) }
    out.writeBoolean(c.catchup != null)
    c.catchup?.let { cu -> out.writeInt(index.getValue(cu.type)); opt(cu.source); out.writeInt(cu.days); out.writeDouble(cu.correctionHours) }
    out.writeBoolean(c.drm != null)
    c.drm?.let { d ->
        out.writeInt(index.getValue(d.scheme)); out.writeUTF(d.license)
        out.writeInt(d.licenseHeaders.size); d.licenseHeaders.forEach { (k, v) -> out.writeUTF(k); out.writeUTF(v) }
        opt(d.manifestType)
    }
    out.writeInt(c.tvgShiftMinutes)
    opt(c.stalkerRef?.encode())
    opt(c.guideLanguage)
}
