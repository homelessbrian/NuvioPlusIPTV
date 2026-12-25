package com.nuvio.tv.livetv.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class XtreamCategoriesTest {
    @Test fun `category names come back by id and in the provider's order`() {
        val (names, order) = readXtreamCategories {
            """[{"category_id":"7","category_name":"News"},{"category_id":"2","category_name":"Films"}]"""
        }
        assertEquals(mapOf("7" to "News", "2" to "Films"), names)
        assertEquals(listOf("News", "Films"), order)
    }

    @Test fun `a failed or unreadable category request is not an empty list`() {
        assertThrows(IOException::class.java) { readXtreamCategories { throw IOException("429") } }
        assertThrows(org.json.JSONException::class.java) { readXtreamCategories { "Too many requests" } }
    }
}
