package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsHomeOfferTest {
    @Test fun aLiveChannelIsOfferedWhenTheSettingIsOn() {
        assertEquals(2 to "a", sportsHomeOffer(keep = true, profileId = 2, channelKey = "a"))
    }

    @Test fun nothingIsOfferedWithTheSettingOffOrNoLiveChannel() {
        assertNull(sportsHomeOffer(keep = false, profileId = 2, channelKey = "a"))
        assertNull(sportsHomeOffer(keep = true, profileId = 2, channelKey = null))
    }
}
