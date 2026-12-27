package com.nuvio.tv.livetv.mui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** How long a step onto another guide page waits for a show there. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuideStepWaitTest {
    private val programs = MutableStateFlow(0)
    private val read = MutableStateFlow(false)

    @Test fun `a page already read with no show there is not waited on`() = runTest {
        read.value = true
        awaitGuideStep(programs, read) { false }
        assertEquals(250L, currentTime)
    }

    @Test fun `the wait ends soon after the read when the page has no show`() = runTest {
        launch { delay(100); read.value = true }
        awaitGuideStep(programs, read) { false }
        assertEquals(350L, currentTime)
    }

    @Test fun `a show that arrives just after the read is still found`() = runTest {
        var there = false
        launch { delay(100); read.value = true; delay(50); there = true; programs.value = 1 }
        awaitGuideStep(programs, read) { there }
        assertEquals(150L, currentTime)
    }

    @Test fun `a show already listed is not waited on`() = runTest {
        awaitGuideStep(programs, read) { true }
        assertEquals(0L, currentTime)
    }

    @Test fun `a page that is never read gives up after two seconds`() = runTest {
        awaitGuideStep(programs, read) { false }
        assertEquals(2_000L, currentTime)
    }
}
