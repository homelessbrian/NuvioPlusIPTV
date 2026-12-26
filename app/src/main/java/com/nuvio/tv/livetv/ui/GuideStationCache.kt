/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.CheckedOutputStream
import okio.FileSystem
import okio.HashingSink
import okio.Path.Companion.toOkioPath
import okio.blackholeSink
import okio.buffer

/** Only duplicate memberships are reusable. Display rows, stream URLs and ranking always use today's channels. */
internal object GuideStationCache {
    // Bump when station identity or matchStations rules change.
    private const val VERSION = 3

    fun fileIn(directory: File) = File(directory, "guide-station-groups")

    inline fun groups(
        file: File, channels: List<LiveChannel>,
        match: (List<LiveChannel>) -> List<List<FamilyMember>>,
    ): List<List<FamilyMember>> {
        val key = signature(channels)
        // Header + checksum, position, country and coast per feed, one size for every two or more.
        if (file.isFile && file.length() in 48L..(48L + 9L * channels.size)) {
            try {
                read(file, channels, key)?.let { return it }
            } catch (_: IOException) {
                // Truncated or evicted while opening. The playlist remains authoritative.
            }
        }
        return match(channels).also { result ->
            try {
                val temp = File.createTempFile("guide-stations-", ".tmp", file.parentFile)
                try {
                    write(temp, channels, key, result)
                    FileSystem.SYSTEM.atomicMove(temp.toOkioPath(), file.toOkioPath())
                } finally {
                    temp.delete()
                }
            } catch (_: IOException) {
                // Full or unavailable cache storage must never prevent the Guide opening.
            }
        }
    }

    private fun read(file: File, channels: List<LiveChannel>, key: ByteArray): List<List<FamilyMember>>? {
        val crc = CRC32()
        DataInputStream(CheckedInputStream(file.inputStream().buffered(), crc)).use { input ->
            if (input.readInt() != VERSION) return null
            val stored = ByteArray(key.size)
            input.readFully(stored)
            if (!stored.contentEquals(key)) return null
            val count = input.readInt()
            if (count !in 0..channels.size / 2) return null
            val groups = ArrayList<List<FamilyMember>>(count)
            var remaining = channels.size
            repeat(count) {
                val size = input.readInt()
                if (size !in 2..remaining) return null
                remaining -= size
                val group = ArrayList<FamilyMember>(size)
                repeat(size) {
                    val index = input.readInt()
                    if (index !in channels.indices) return null
                    val country = input.readUnsignedShort()
                    val name = if (country == 0) "" else "${(country shr 8).toChar()}${(country and 0xff).toChar()}"
                    group.add(FamilyMember(channels[index], name, input.readBoolean()))
                }
                groups.add(group)
            }
            val checksum = crc.value
            return groups.takeIf { input.readLong() == checksum && input.read() == -1 }
        }
    }

    private fun write(file: File, channels: List<LiveChannel>, key: ByteArray, groups: List<List<FamilyMember>>) {
        val positions = IdentityHashMap<LiveChannel, Int>()
        for (group in groups) for (member in group) positions[member.channel] = -1
        channels.forEachIndexed { index, channel -> if (positions.containsKey(channel)) positions[channel] = index }
        val crc = CRC32()
        DataOutputStream(CheckedOutputStream(file.outputStream().buffered(), crc)).use { out ->
            out.writeInt(VERSION)
            out.write(key)
            out.writeInt(groups.size)
            for (group in groups) {
                out.writeInt(group.size)
                for (member in group) {
                    out.writeInt(positions.getValue(member.channel))
                    out.writeShort(if (member.country.length != 2) 0 else (member.country[0].code shl 8) or member.country[1].code)
                    out.writeBoolean(member.east)
                }
            }
            out.writeLong(crc.value)
        }
    }

    /** Ordered, length-delimited inputs to GuideStationIdentities and the duplicate-key check. */
    private fun signature(channels: List<LiveChannel>): ByteArray {
        val hashing = HashingSink.sha256(blackholeSink())
        hashing.buffer().use { out ->
            out.writeInt(channels.size)
            fun field(text: String) {
                out.writeInt(text.length)
                out.writeUtf8(text)
            }
            for (channel in channels) {
                field(channel.key)
                field(channel.name)
                field(channel.group)
                field(channel.tvgId.orEmpty())
            }
        }
        return hashing.hash.toByteArray()
    }
}
