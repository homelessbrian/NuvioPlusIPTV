package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedSignInTest {
    private val saved = mutableMapOf<Int, String>()
    private val signIns = SharedSignIn({ saved[it] }) { slot, value ->
        if (value == null) saved.remove(slot) else saved[slot] = value
    }

    @Test fun `a sign-in stays with its profile until it is shared`() {
        saved[1] = "one"
        assertEquals(1, signIns.slotFor(1))
        assertEquals(2, signIns.slotFor(2))
    }

    @Test fun `a shared sign-in reaches profiles without one of their own`() {
        saved[1] = "one"
        saved[3] = "three"
        signIns.share(1, "one")
        assertEquals(SharedSignIn.SHARED, signIns.slotFor(1))
        assertEquals(SharedSignIn.SHARED, signIns.slotFor(2))
        assertEquals(3, signIns.slotFor(3))
        assertEquals("one", saved[SharedSignIn.SHARED])
        assertNull(saved[1])
    }

    @Test fun `going back to one profile takes it away from the others`() {
        signIns.share(1, "one")
        signIns.keep(2, "one")
        assertEquals("one", saved[2])
        assertEquals(1, signIns.slotFor(1))
        assertNull(saved[SharedSignIn.SHARED])
    }

    @Test fun `a second sign-in cannot take over the shared one`() {
        saved[1] = "one"
        saved[2] = "two"
        signIns.share(1, "one")
        assertFalse(signIns.canShare(2))
        signIns.share(2, "two")
        assertEquals("one", saved[SharedSignIn.SHARED])
        assertEquals("two", saved[2])
        assertTrue(signIns.canShare(1))
        assertTrue(signIns.canShare(3))
    }

    @Test fun `temporary profiles never share`() {
        signIns.share(1, "one")
        assertEquals(-2, signIns.slotFor(-2))
    }
}
