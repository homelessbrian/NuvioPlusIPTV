package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.*
import org.junit.Test

class EnglishEventGuideTest {
    private fun show(title: String, at: Long = 0) =
        EpgProgram(at, at + 1000, title, providerProgramId = "archive-$at")

    @Test fun `an English alternative preserves the event and its original archive identity`() {
        val listed = show("Кошарка").copy(englishTitle = "Basketball")
        val guide = englishEventGuide(mapOf("event" to EventName.NON_ENGLISH), mapOf("event" to listOf(listed)), emptyMap())
        assertTrue(guide.hiddenEventKeys.isEmpty())
        assertEquals(EnglishEventLabel(true, "Basketball"), guide.eventLabels["event"])
        assertFalse(guide.programOverrides.containsKey("event"))
        assertEquals("Кошарка", listed.title)
        assertEquals("archive-0", listed.providerProgramId)
    }

    @Test fun `foreign event names with an empty or placeholder schedule stay out of English`() {
        val names = mapOf("empty" to EventName.NON_ENGLISH, "placeholder" to EventName.NON_ENGLISH,
            "ordinaryEvent" to EventName.READABLE)
        val guide = englishEventGuide(names, mapOf("placeholder" to listOf(show("Schedule unavailable"))), emptyMap())
        assertEquals(setOf("empty", "placeholder"), guide.hiddenEventKeys)
    }

    @Test fun `mixed schedule hides individual foreign blocks and leaves regular stations alone`() {
        val arabic = show("كرة السلة")
        val dutch = show("Open kampioenschap", 1000).copy(onlyNonEnglishTitles = true)
        val english = show("Quarter-finals", 2000)
        val listings = listOf(arabic, dutch, english)
        val guide = englishEventGuide(mapOf("event" to EventName.SLOT_NUMBER, "foreignOnly" to EventName.SLOT_NUMBER),
            mapOf("event" to listings, "ordinaryStation" to listings, "foreignOnly" to listOf(dutch)), emptyMap())
        assertEquals(setOf("foreignOnly"), guide.hiddenEventKeys)
        assertEquals(listOf(english), guide.programOverrides["event"])
        assertSame(english, guide.programOverrides["event"]!!.single())
        assertFalse(guide.programOverrides.containsKey("ordinaryStation"))
    }

    @Test fun `inferred foreign text is filtered and distinct English games never rename a feed to just one`() {
        val inferred = mapOf("slot" to listOf(show("直接対決")), "station" to listOf(show("Match")))
        val guide = englishEventGuide(mapOf("slot" to EventName.SLOT_NUMBER, "multi" to EventName.NON_ENGLISH),
            mapOf("multi" to listOf(show("Semi-final"), show("Final", 1000))), inferred)
        assertEquals(setOf("slot"), guide.hiddenEventKeys)
        assertEquals(EnglishEventLabel(true, null), guide.eventLabels["multi"])
        assertSame(inferred["station"], guide.programOverrides["station"])
    }

    @Test fun `a readable event name survives when its programme only offers a foreign title`() {
        val mislabeled = show("نهائي الكأس").copy(englishTitle = "نهائي الكأس")
        val names = mapOf("eaglesVsCowboys" to EventName.READABLE, "ppv12" to EventName.SLOT_NUMBER)
        val guide = englishEventGuide(names, names.keys.associateWith { listOf(mislabeled) }, emptyMap())
        assertEquals(setOf("ppv12"), guide.hiddenEventKeys)
        assertEquals(emptyList<EpgProgram>(), guide.programOverrides["eaglesVsCowboys"])
        assertEquals("Cup final", show("Cup final").copy(englishTitle = "نهائي الكأس").preferredEnglishEventTitle())
    }
}
