package com.nuvio.tv.livetv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideNameMatchersTest {
    @Test fun `reused matchers preserve name cleanup and country detection across inputs`() {
        val matchers = LiveTvRepository.GuideNameMatchers()
        val inputs = listOf(
            "",
            " WXYZ 60 FPS HD ",
            "UK | Sky Sports 4K (Backup)",
            "📺 TV: A&E [East]",
            "GloboSP.com.BR",
            "TV1.bg@HD",
            "Canal ᴿᴬᵂ ⁶⁰ᶠᵖˢ",
            "ČT Sport HD",
            "RTÉ One.ie",
            "UK\u00a0| BT Sport (HD)",
            "Das Erste.de",
            "東京 MX",
            "News24.co.za",
            "Movie 11\nHD",
            "RTVE.es",
        )
        repeat(3) {
            for (input in inputs) {
                assertEquals(input, LiveTvRepository.normalize(input), LiveTvRepository.normalize(input, matchers))
                assertEquals(input, LiveTvRepository.idName(input), LiveTvRepository.idName(input, matchers))
                assertEquals(input, LiveTvRepository.guideCountry(input), LiveTvRepository.guideCountry(input, matchers))
            }
        }
        assertEquals("skysports", LiveTvRepository.normalize("UK | Sky Sports 4K (Backup)", matchers))
        assertEquals("globosp", LiveTvRepository.idName("GloboSP.com.BR", matchers))
        assertEquals("bg", LiveTvRepository.guideCountry("TV1.bg@HD", matchers))
    }
}
