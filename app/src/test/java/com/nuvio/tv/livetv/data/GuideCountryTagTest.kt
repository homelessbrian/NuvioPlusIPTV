package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideCountryTagTest {
    private fun channel(key: String, name: String, group: String = "General") =
        LiveChannel(key, "src", "Playlist", name, null, null, null, group, group, 1, "http://127.0.0.1/$key")

    @Test fun `country tag scanner matches the original prefix and group fallback`() {
        val original = Regex("""^\s*[\[(]?([A-Za-z]{2})[\])]?\s*[|:\-]""")
        fun area(text: String): String? = original.find(text)?.let { match ->
            LiveTvRepository.guideCountry("fixture.${match.groupValues[1]}")
        }
        val examples = listOf("", "FR", "UK| TV", "[uS]: TV", "(AT]- Mixed", "[ca | TV", "TV-FR", "France: TV",
            "\t\r\n\u000B\u000C(Be) \t| TV", "\u00A0DE| TV", "DE\u2003| TV", "\u0085DE| TV", "DÉ| TV",
            "fR \t- TV", "(bg:-", "CRO| TV", "[en]| TV")
        for (name in examples) for (group in examples) {
            val channel = LiveChannel("test", "test", "Playlist", name, null, null, null, "group", group, 1, "http://127.0.0.1/test")
            assertEquals("name=$name group=$group", area(name) ?: area(group), LiveTvRepository.channelCountry(channel))
        }
    }

    @Test fun `sameCountry avoids copying mixed-country buckets and shares uniform ones`() {
        val us = channel("us", "US| Discovery")
        val uk = channel("uk", "UK| Discovery")
        val untagged = channel("any", "Discovery")

        val uniform = listOf(us, untagged)
        assertSame(uniform, LiveTvRepository.sameCountry(uniform, "usca"))
        assertSame(uniform, LiveTvRepository.sameCountry(uniform, null))

        val mixed = listOf(us, uk, untagged)
        val filtered = LiveTvRepository.sameCountry(mixed, "usca")
        assertTrue(filtered is LiveTvRepository.CountryFilteredHits)
        assertEquals(2, filtered.size)
        assertEquals(listOf(us, untagged), filtered.toList())

        assertTrue(LiveTvRepository.sameCountry(listOf(uk), "usca").isEmpty())
    }

    @Test fun `addHit deduplicates repeated views of the same bucket`() {
        val us = channel("us", "US| Discovery")
        val uk = channel("uk", "UK| Discovery")
        val other = channel("other", "US| Discovery HD")
        val mixed = listOf(us, uk)
        val secondBucket = listOf(other)

        val hits = HashMap<String, Collection<LiveChannel>>()
        val firstView = LiveTvRepository.sameCountry(mixed, "usca")
        val duplicateView = LiveTvRepository.sameCountry(mixed, "usca")
        LiveTvRepository.addHit(hits, "disc.us", firstView)
        LiveTvRepository.addHit(hits, "disc.us", duplicateView)
        assertSame(firstView, hits["disc.us"])

        LiveTvRepository.addHit(hits, "disc.us", secondBucket)
        LiveTvRepository.addHit(hits, "disc.us", LiveTvRepository.sameCountry(mixed, "usca"))
        LiveTvRepository.addHit(hits, "disc.us", secondBucket)

        val merged = hits["disc.us"] as LiveTvRepository.MergedHits
        assertEquals(2, merged.parts.size)
        assertEquals(listOf(us, other), merged.toList())
    }
}
