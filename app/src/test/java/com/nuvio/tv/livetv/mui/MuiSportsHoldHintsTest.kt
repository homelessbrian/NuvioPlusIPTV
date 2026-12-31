package com.nuvio.tv.livetv.mui

import com.nuvio.tv.R
import org.junit.Assert.assertEquals
import org.junit.Test

class MuiSportsHoldHintsTest {
    @Test fun withTheVideoWindowOffHoldOkIsSaidToGoFullScreen() {
        assertEquals(R.string.msp_sections_hint_full, holdOkSectionsHint(live = true, okPlays = false, videoWindow = false))
        assertEquals(R.string.msp_on_n_channels_hold_full, holdOkChannelsHint(live = false, okPlays = true, videoWindow = false))
    }

    @Test fun theOtherHintsStayAsTheyWere() {
        assertEquals(R.string.msp_sections_hint, holdOkSectionsHint(live = false, okPlays = true, videoWindow = true))
        assertEquals(R.string.msp_on_n_channels_hold, holdOkChannelsHint(live = true, okPlays = false, videoWindow = true))
        assertEquals(R.string.msp_sections_hint_ok_plays, holdOkSectionsHint(live = true, okPlays = true, videoWindow = false))
        assertEquals(R.string.msp_on_n_channels_ok_plays, holdOkChannelsHint(live = true, okPlays = true, videoWindow = false))
    }
}
