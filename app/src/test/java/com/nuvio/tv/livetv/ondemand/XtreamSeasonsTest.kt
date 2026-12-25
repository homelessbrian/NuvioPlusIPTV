package com.nuvio.tv.livetv.ondemand

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XtreamSeasonsTest {
    @Test
    fun `seasons sent as an object are read`() {
        val seasons = xtreamSeasons(JSONObject("""{"episodes":{"1":[{"id":"10"}],"2":[{"id":"20"}]}}"""))!!
        assertEquals("20", seasons.getJSONArray("2").getJSONObject(0).getString("id"))
    }

    @Test
    fun `seasons sent as a list are read, numbered from 0`() {
        val seasons = xtreamSeasons(JSONObject("""{"episodes":[[{"id":"10"}],[{"id":"20"}]]}"""))!!
        assertEquals("10", seasons.getJSONArray("0").getJSONObject(0).getString("id"))
        assertEquals("20", seasons.getJSONArray("1").getJSONObject(0).getString("id"))
    }

    @Test
    fun `a reply without episodes has no seasons`() {
        assertNull(xtreamSeasons(JSONObject("{}")))
    }
}
