package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelNameTagsTest {

    @Test
    fun `provider tags in front come off the name`() {
        assertEquals(listOf("UK") to "TNT Sports Ultimate", ChannelNameTags.split("UK: TNT Sports Ultimate"))
        assertEquals(listOf("CA", "NOW") to "TNT Sports 1", ChannelNameTags.split("CA: NOW: TNT Sports 1"))
        assertEquals(listOf("VIP") to "TNT Sports 1", ChannelNameTags.split("VIP: TNT Sports 1"))
        assertEquals(listOf("US") to "ESPN", ChannelNameTags.split("US | ESPN"))
        assertEquals(listOf("HD") to "Sky Sports", ChannelNameTags.split("[HD] Sky Sports"))
        assertEquals(listOf("FHD") to "beIN 1", ChannelNameTags.split("FHD: beIN 1"))
    }

    @Test
    fun `names without tags stay as they are`() {
        assertEquals(emptyList<String>() to "EVERTON", ChannelNameTags.split("EVERTON"))
        assertEquals(emptyList<String>() to "ESPN: Live", ChannelNameTags.split("ESPN: Live"))
        assertEquals(emptyList<String>() to "BT Sport 1", ChannelNameTags.split("BT Sport 1"))
        // Never leaves the name empty or a single letter.
        assertEquals(emptyList<String>() to "UK: A", ChannelNameTags.split("UK: A"))
    }
}
