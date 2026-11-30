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

    @Test
    fun `quality words come out of the name`() {
        assertEquals(emptyList<String>() to "SKY SPORTS", ChannelNameTags.split("SKY SPORTS 4K 3840P"))
        assertEquals(emptyList<String>() to "SKY SPORTS 1", ChannelNameTags.split("SKY SPORTS 1 \u1D41\u1D34\u1D30 \u00B3\u2078\u2074\u2070\u1D3E"))
        assertEquals(listOf("UK") to "SKY SPORTS PREMIER LEAGUE", ChannelNameTags.split("UK: SKY SPORTS PREMIER LEAGUE FHD 50fps"))
        assertEquals(emptyList<String>() to "BT Sport 1", ChannelNameTags.split("BT Sport 1 (4K)"))
        assertEquals(emptyList<String>() to "TNT Sports 1", ChannelNameTags.split("TNT Sports 1 - UHD"))
        assertEquals(emptyList<String>() to "Sky Sports", ChannelNameTags.split("Sky Sports Ultra HD"))
        assertEquals(emptyList<String>() to "Sky Sports F1", ChannelNameTags.split("Sky Sports F1 4K/UHD"))
        assertEquals(emptyList<String>() to "DAZN 1", ChannelNameTags.split("DAZN 1 1920x1080 25fps"))
        // A name that is nothing but quality words stays as it is.
        assertEquals(emptyList<String>() to "4K UHD", ChannelNameTags.split("4K UHD"))
    }
}
