package com.nuvio.tv.ui.screens.player.openings

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnimeThemesTest {
    @get:Rule val folder = TemporaryFolder()

    private val asked = mutableListOf<Int>()
    private val heard = mutableListOf<String>()
    private var isOffline = false

    private fun entry(episodes: String, sound: Int, host: String = "a.animethemes.moe", size: Long = 4_000_000) =
        """{"episodes":"$episodes","videos":{"nodes":[{"audio":{"id":$sound,"link":"https://$host/$sound.ogg","size":$size}}]}}"""

    private fun theme(type: String, vararg entries: String) = """{"type":"$type","group":null,"entries":[${entries.joinToString(",")}]}"""

    private fun songs(vararg themes: String, sounds: List<Int> = emptyList()): AnimeSongs {
        val known = sounds.joinToString(",") { """"$it":{"seconds":${80 + it},"signature":"AQ=="}""" }
        return OpeningJson.decodeFromString("""{"anime":{"themes":[${themes.joinToString(",")}]},"sounds":{$known}}""")
    }

    private fun animeThemes(vararg themes: String) = AnimeThemes(
        folder.root,
        ask = {
            asked += it
            if (isOffline) throw IOException("offline")
            """{"data":{"filterAnimeByExternalSite":[{"themes":[${themes.joinToString(",")}]}]}}"""
        },
        listenTo = { link ->
            heard += link.substringAfterLast('/')
            if (isOffline) throw IOException("offline")
            AnimeSongs.Sound(80.0 + link.substringAfterLast('/').removeSuffix(".ogg").toInt(), "AQ==")
        },
    )

    @Test
    fun `nobody is asked for what the database has`() = runBlocking {
        val ready = songs(theme("OP", entry("1-12", 1)), sounds = listOf(1))
        assertEquals(ready.sounds, animeThemes().songs(7, 3, "OP", ready)!!.sounds)
        assertTrue(asked.isEmpty() && heard.isEmpty())
    }

    @Test
    fun `only the song the episode lacks is downloaded and only once`() = runBlocking {
        val themes = animeThemes(theme("OP", entry("1-12", 1), entry("13-", 2)), theme("ED", entry("1-", 3)))
        val ready = songs(theme("OP", entry("1-12", 1)), sounds = listOf(1))
        assertEquals(listOf(82.0, 81.0), themes.songs(7, 13, "OP", ready)!!.openings(13).map { it.seconds })
        assertEquals(listOf("2.ogg"), heard)
        assertEquals(listOf(82.0, 81.0), themes.songs(7, 14, "OP", ready)!!.openings(14).map { it.seconds })
        assertEquals(listOf(7), asked)
        assertEquals(listOf("2.ogg"), heard)
        assertEquals("without asking anybody", listOf(82.0, 81.0), themes.known(7, 13, ready)!!.openings(13).map { it.seconds })
        assertEquals(83.0, themes.songs(7, 13, "ED", ready)!!.endings(13).first().seconds, 0.0)
        // The database has it by now.
        val newer = songs(theme("OP", entry("1-12", 1), entry("13-", 5)), sounds = listOf(1, 5))
        assertEquals(85.0, themes.songs(7, 13, "OP", newer)!!.openings(13).first().seconds, 0.0)
    }

    @Test
    fun `a list without the episode is asked for again after half a day`() = runBlocking {
        val themes = animeThemes(theme("OP", entry("1-12", 1)))
        themes.songs(7, 13, "OP", null)
        themes.songs(7, 13, "OP", null)
        assertEquals(1, asked.size)
        val kept = File(folder.root, "7.json")
        val day = 24 * 3_600_000L
        kept.writeText(kept.readText().replace(Regex("\"asked\":\\d+"), "\"asked\":${System.currentTimeMillis() - day}"))
        themes.songs(7, 3, "OP", null)
        assertEquals("that episode's song is there", 1, asked.size)
        themes.songs(7, 13, "OP", null)
        assertEquals(2, asked.size)
    }

    @Test
    fun `nothing is known while AnimeThemes can't be asked`() = runBlocking {
        isOffline = true
        assertNull(animeThemes().songs(7, 1, "OP", null))
        val ready = songs(theme("OP", entry("1-", 1)))
        assertTrue(animeThemes().songs(7, 1, "OP", ready)!!.openings(1).isEmpty())
        assertEquals(1, heard.size)
    }

    @Test
    fun `only songs from AnimeThemes are downloaded and no long ones`() = runBlocking {
        val themes = animeThemes(theme("OP", entry("1-", 1, host = "example.com"), entry("1-", 2, size = 40_000_000)))
        assertTrue(themes.songs(7, 1, "OP", null)!!.openings(1).isEmpty())
        assertTrue(heard.isEmpty())
    }
}
