package com.nuvio.tv.core.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class AddonsNewToAccountTest {
    private val defaults = listOf("https://start.example")

    private fun new(local: List<String>, account: List<String>) = addonsNewToAccount(local, account, defaults) { it.lowercase() }

    @Test
    fun `only what was added here is sent, never the add-ons a new device starts with`() {
        assertEquals(
            listOf("https://added.example"),
            new(listOf("https://start.example", "https://Known.example", "https://added.example"), listOf("https://known.example"))
        )
    }

    @Test
    fun `an account without add-ons gets the whole list`() {
        val local = listOf("https://start.example", "https://added.example")
        assertEquals(local, new(local, emptyList()))
    }
}
