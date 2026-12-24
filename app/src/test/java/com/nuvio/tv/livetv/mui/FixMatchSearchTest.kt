package com.nuvio.tv.livetv.mui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class FixMatchSearchTest {
    @Test fun `a replaced search doesn't overwrite what the new one found`() = runBlocking {
        var results = listOf<String>()
        val slow = launch { results = foundOrNone { CompletableDeferred<List<String>>().await() } }
        yield()
        slow.cancel()
        results = foundOrNone { listOf("found") }
        slow.join()
        assertEquals(listOf("found"), results)
    }

    @Test fun `a failed search finds nothing`() = runBlocking {
        assertEquals(emptyList<String>(), foundOrNone<String> { error("no connection") })
    }
}
