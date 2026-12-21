package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideCountryTagTest {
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
}
