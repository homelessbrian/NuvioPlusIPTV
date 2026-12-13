package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.PlaylistSource
import java.io.BufferedReader
import java.net.URLEncoder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A curated lineup changes display and guide metadata while transport comes from the login. */
internal object XtreamLineup {
    data class Result(val channels: List<LiveChannel>, val nextNumber: Int, val unmatched: Int)

    fun apply(
        reader: BufferedReader,
        providerChannels: List<LiveChannel>,
        source: PlaylistSource,
        multiplePlaylists: Boolean,
        firstNumber: Int
    ): Result {
        val base = source.xtreamBase().toHttpUrlOrNull()
        val username = source.xtreamUsername.trim()
        val password = source.xtreamPassword.trim()
        val encodedUser = URLEncoder.encode(username, "UTF-8")
        val encodedPass = URLEncoder.encode(password, "UTF-8")
        val basePath = base?.encodedPath?.trimEnd('/')
        val byStreamId = UniqueChannels()
        val byGuideId = UniqueChannels()
        val byName = UniqueChannels()
        val providerKeys = HashSet<String>()
        for (channel in providerChannels) {
            byStreamId.put(streamId(channel.url), channel)
            byGuideId.put(channel.tvgId?.trim(), channel)
            byName.put(nameKey(channel.name), channel)
            byName.put(channel.tvgName?.let(::nameKey), channel)
            providerKeys += channel.key
        }

        val selected = ArrayList<LiveChannel>()
        val usedKeys = HashSet<String>()
        val occurrences = HashMap<String, Int>()
        var nextNumber = firstNumber
        var unmatched = 0
        M3uParser.read(reader, skip = { PlaylistLinks.classify(it) == PlaylistLinks.Kind.VOD }) { entry ->
            val fromStream = entry.url.toHttpUrlOrNull()?.takeIf { link ->
                // IDs are provider-local. Recognize Xtream-shaped links to the provider or to
                // an address carrying the same login, such as a configured backup host.
                val parts = link.encodedPathSegments
                val sameLogin = parts.size >= 3 && username.isNotEmpty() && password.isNotEmpty() &&
                    (parts[parts.size - 3] == encodedUser || link.pathSegments[parts.size - 3] == username) &&
                    (parts[parts.size - 2] == encodedPass || link.pathSegments[parts.size - 2] == password)
                val sameServer = if (base != null && basePath != null && link.host == base.host && link.port == base.port &&
                    link.encodedPath.startsWith("$basePath/")) {
                    val route = link.encodedPath.substringAfter("$basePath/", "").split('/')
                    route.size == 3 || (route.size == 4 && route[0].equals("live", ignoreCase = true))
                } else false
                sameLogin || sameServer
            }?.let { byStreamId[streamId(it.encodedPath)] }
            val provider = fromStream ?: byGuideId[entry.tvgId?.trim()] ?:
                byName[nameKey(entry.name)] ?: byName[entry.tvgName?.let(::nameKey)]
            if (provider == null) {
                unmatched++
                return@read
            }

            var key = provider.key
            // Lists can include a channel more than once, e.g. in both its country and sports.
            if (!usedKeys.add(key)) {
                var count = occurrences.getOrDefault(key, 1)
                do {
                    count++
                    key = "${provider.key}|lineup#$count"
                } while (key in providerKeys || !usedKeys.add(key))
                occurrences[provider.key] = count
            }
            val group = entry.group?.ifBlank { null } ?: "Uncategorized"
            val number = entry.chno ?: nextNumber
            nextNumber = maxOf(nextNumber, number) + 1
            selected += provider.copy(
                key = key,
                name = entry.name,
                tvgId = entry.tvgId?.ifBlank { null } ?: provider.tvgId,
                tvgName = entry.tvgName?.ifBlank { null } ?: entry.name,
                logo = entry.logo?.ifBlank { null } ?: provider.logo,
                group = group,
                groupId = if (multiplePlaylists) "${provider.sourceId}::$group" else group,
                number = number,
                autoNumber = entry.chno == null,
                tvgShiftMinutes = if (entry.tvgShiftMinutes != 0) entry.tvgShiftMinutes else provider.tvgShiftMinutes,
                guideLanguage = entry.guideLanguage ?: provider.guideLanguage
            )
        }
        return Result(selected, nextNumber, unmatched)
    }

    /** Two distinct streams with the same name or guide ID cannot be resolved by that field. */
    private class UniqueChannels {
        private val matches = HashMap<String, LiveChannel?>()

        fun put(key: String?, channel: LiveChannel) {
            if (key.isNullOrBlank()) return
            if (key !in matches) matches[key] = channel
            else if (matches[key]?.url != channel.url) matches[key] = null
        }

        operator fun get(key: String?): LiveChannel? = key?.let(matches::get)
    }

    private val livePath = Regex("""/(?:live/)?[^/]+/[^/]+/(\d+)(?:\.(?:ts|m3u8))?$""", RegexOption.IGNORE_CASE)
    private val whitespace = Regex("""\s+""")

    private fun streamId(url: String): String? = livePath.find(url.substringBefore('?'))?.groupValues?.get(1)
    private fun nameKey(name: String): String = name.trim().lowercase().replace(whitespace, " ")
}
