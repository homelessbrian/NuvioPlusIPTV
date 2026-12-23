package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePagingTest {
    private data class Page(val number: Int, val items: List<String>, val last: Boolean = false)

    private fun load(pages: List<Page>, from: Int = 0) = loadShownPage(
        from = pages[from],
        fetch = { pages.getOrNull(it.number + 1) },
        shown = { page -> page.items.filterNot { it == "watched" } },
        hasItems = { it.items.isNotEmpty() },
        hasNext = { !it.last }
    )

    private fun page(number: Int, vararg items: String, last: Boolean = false) = Page(number, items.toList(), last)

    @Test fun `a fully filtered page leads to the next one`() {
        val result = load(listOf(page(0, "a"), page(1, "watched"), page(2, "b")))

        assertEquals(listOf("b"), result.items)
        assertEquals(2, result.group.number)
        assertTrue(result.canLoadMore)
    }

    @Test fun `stops after a limit but keeps the list open`() {
        val result = load(listOf(page(0, "a")) + (1..20).map { page(it, "watched") })

        assertEquals(MAX_PAGES_PER_LOAD, result.group.number)
        assertTrue(result.canLoadMore)
        assertFalse(result.failed)
    }

    @Test fun `ends on an empty page or the last page`() {
        assertFalse(load(listOf(page(0, "a"), page(1), page(2, "b"))).canLoadMore)
        assertFalse(load(listOf(page(0, "a"), page(1, "watched", last = true))).canLoadMore)
        assertFalse(load(listOf(page(0, "a"))).canLoadMore)
    }

    @Test fun `a failure keeps the last page that loaded`() {
        val pages = listOf(page(0, "a"), page(1, "watched"))
        val result = loadShownPage(
            from = pages[0],
            fetch = { if (it.number == 0) pages[1] else error("offline") },
            shown = { emptyList<String>() },
            hasItems = { true },
            hasNext = { true }
        )

        assertTrue(result.failed)
        assertTrue(result.canLoadMore)
        assertEquals(1, result.group.number)
    }
}
