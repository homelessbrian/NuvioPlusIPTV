package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import kotlin.test.*

class GuideChannelSignatureTest {
    private fun channel(key: String) = LiveChannel(key, "provider", "Provider", "Channel $key", "epg-$key", null,
        null, "group", "Group", 1, "https://example.invalid/$key")

    @Test fun orderingTransportArtworkAndNumbersDoNotInvalidateMatching() {
        val a = channel("a"); val b = channel("b")
        val before = guideChannelSignature(listOf(a, b))
        assertEquals(before, guideChannelSignature(listOf(b.copy(url = "https://new.invalid", number = 9,
            logo = "changed", headers = mapOf("User-Agent" to "new"), sourceName = "Renamed"), a)))
    }

    @Test fun everyMatchingFieldAndMembershipInvalidates() {
        val c = channel("a"); val before = guideChannelSignature(listOf(c))
        for (changed in listOf(c.copy(key = "new"), c.copy(sourceId = "new"), c.copy(groupId = "new"),
            c.copy(name = "new"), c.copy(tvgId = "new"), c.copy(tvgName = "new"), c.copy(tvgShiftMinutes = 60))) {
            assertNotEquals(before, guideChannelSignature(listOf(changed)))
        }
        assertNotEquals(before, guideChannelSignature(emptyList()))
        assertNotEquals(before, guideChannelSignature(listOf(c, c)))
    }

    @Test fun javaHashCollisionsAndFieldBoundariesRemainDistinct() {
        val c = channel("a")
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertNotEquals(guideChannelSignature(listOf(c.copy(name = "Aa"))), guideChannelSignature(listOf(c.copy(name = "BB"))))
        assertNotEquals(guideChannelSignature(listOf(c.copy(tvgId = "ab", tvgName = "c"))),
            guideChannelSignature(listOf(c.copy(tvgId = "a", tvgName = "bc"))))
        assertNotEquals(guideChannelSignature(listOf(c.copy(tvgName = null))), guideChannelSignature(listOf(c.copy(tvgName = ""))))
    }
}
