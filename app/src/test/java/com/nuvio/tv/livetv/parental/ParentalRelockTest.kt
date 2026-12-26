package com.nuvio.tv.livetv.parental

import com.nuvio.tv.livetv.model.LiveTvSettings
import java.io.IOException
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentalRelockTest {
    private val pin = LiveTvSettings(parentalPin = "0000")

    @After fun lockAgain() = ParentalControls.relockAll()

    private fun openEverything() {
        ParentalControls.unlock("one::Kept", "0000", pin)
        ParentalControls.unlockAdult("0000", pin)
        ParentalControls.unlockLogins("0000", pin)
        ParentalControls.unlockRecordings("0000", pin)
    }

    private fun groupLocked() = ParentalControls.isLocked("one::Kept", "Kept", pin, setOf("one::Kept"))

    @Test fun `locking everything again closes groups, adult titles, logins and recordings`() {
        openEverything()
        assertFalse(groupLocked())
        ParentalControls.relockAll()
        assertTrue(groupLocked())
        assertTrue(ParentalControls.adultLocked(pin))
        assertTrue(ParentalControls.loginsLocked(pin.copy(lockLogins = true)))
        assertFalse(ParentalControls.recordingsUnlocked.value)
    }

    @Test fun `one group can be locked again`() {
        openEverything()
        ParentalControls.relock("one::Kept")
        assertTrue(groupLocked())
        assertFalse(ParentalControls.adultLocked(pin))
    }

    @Test fun `a changed profile or PIN locks again, the first one seen does not`() = runBlocking {
        openEverything()
        ParentalControls.relockOnChange(listOf<Any>(1 to "0000", 1 to "0000").asFlow())
        assertFalse(groupLocked())
        ParentalControls.relockOnChange(listOf<Any>(1 to "0000", 2 to "0000").asFlow())
        assertTrue(groupLocked())
    }

    @Test fun `settings that can't be read for a moment don't stop the locking`() = runTest {
        openEverything()
        var reads = 0
        ParentalControls.relockOnChange(flow<Any> {
            emit(1 to "0000")
            if (reads++ == 0) throw IOException("made-up read error")
        })
        assertEquals(2, reads)
        assertFalse(groupLocked())
        reads = 0
        ParentalControls.relockOnChange(flow<Any> {
            emit((if (reads == 0) 1 else 2) to "0000")
            if (reads++ == 0) throw IOException("made-up read error")
        })
        assertTrue(groupLocked())
    }

    @Test fun `renaming an adult group keeps it locked`() {
        listOf("one::XXX", "XXX").forEach { id ->
            assertTrue(id, ParentalControls.isLocked(id, "Late Night", pin, emptySet()))
        }
        assertFalse(ParentalControls.isLocked("one::Films", "Late Night", pin, emptySet()))
        // A playlist's own name doesn't count.
        assertFalse(ParentalControls.isLocked("XXX::Films", "Films", pin, emptySet()))
        assertFalse(ParentalControls.isLocked("one::XXX", "Late Night", pin.copy(lockAdultContent = false), emptySet()))
    }

    @Test fun `adult channels stay out of Recently Watched`() {
        assertFalse(ParentalControls.listedAsRecent("Channel 1", "XXX"))
        assertFalse(ParentalControls.listedAsRecent("XXX 1", "Films"))
        assertTrue(ParentalControls.listedAsRecent("News", "Live"))
    }
}
