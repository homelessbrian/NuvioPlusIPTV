package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.BackupSection
import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupCountrySectionsTest {
    private fun feed(key: String) = LiveChannel(key, "p", "P", key, null, null, null, "p/g", "G", 1, "https://example.invalid/$key")
    private fun one(list: List<LiveChannel>) = if (list.isEmpty()) emptyList() else listOf(BackupSection("s", "Playlist", false, list))
    private val name: (String) -> String = { it.ifEmpty { "unknown" } }

    @Test fun oneCountryLooksAsBefore() {
        val copies = listOf(feed("a"), feed("b"))
        val sections = byCountry(copies, copies, mapOf("a" to "ca", "b" to "ca"), name, ::one)
        assertEquals(listOf("" to copies), sections.map { it.title to it.channels })
    }

    @Test fun otherCountriesFollowTheOwnOneUnderTheirNames() {
        val (a, b, c, d) = listOf("a", "b", "c", "d").map(::feed)
        val game = feed("game")
        val countries = mapOf("a" to "ca", "b" to "ca", "c" to "us", "d" to "")
        val sections = byCountry(listOf(game, a, b, c, d), listOf(a, b, c, d), countries, name, ::one)
        assertEquals(listOf("ca" to listOf(game, a, b), "us" to listOf(c), "unknown" to listOf(d)),
            sections.map { it.title to it.channels })
    }

    @Test fun headingsThatRepeatGiveWayToTheCountry() {
        val copies = listOf(feed("a"), feed("b"))
        val sameName: (List<LiveChannel>) -> List<BackupSection> =
            { list -> list.map { BackupSection("s:${it.key}", "Xtream", false, listOf(it)) } }
        val sections = byCountry(copies, copies, mapOf("a" to "ca", "b" to "ca"), name, sameName)
        assertEquals(listOf("ca" to copies), sections.map { it.title to it.channels })
    }

    @Test fun severalCountriesAreHeadedByCountryOnly() {
        val copies = listOf(feed("a"), feed("b"), feed("c"))
        val apart: (List<LiveChannel>) -> List<BackupSection> =
            { list -> list.map { BackupSection("s:${it.key}", "Playlist ${it.key}", false, listOf(it)) } }
        val sections = byCountry(copies, copies, mapOf("a" to "ca", "b" to "ca", "c" to "us"), name, apart)
        assertEquals(listOf("ca" to copies.take(2), "us" to copies.drop(2)), sections.map { it.title to it.channels })
    }
}
