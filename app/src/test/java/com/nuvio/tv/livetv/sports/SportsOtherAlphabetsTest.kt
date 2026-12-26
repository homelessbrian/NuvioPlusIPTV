package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guides and channel names in other alphabets. All listings here are made up. */
class SportsOtherAlphabetsTest {
    private fun norm(s: String) = SportsCatalog.norm(s)
    private fun finds(title: String, name: String) = SportsCatalog.hasWord(norm(title), norm(name).trim())

    @Test fun `titles keep their letters`() {
        assertEquals(" כדורגל ארסנל נגד צ לסי ", norm("כדורגל: ארסנל נגד צ'לסי"))
        assertEquals(" الدوري الانجليزي الاهلي ", norm("الدوري الإنجليزي - الأهلي"))
        assertEquals(" футбол арсенал челси ", norm("Футбол. Арсенал — Челси"))
        assertEquals(" ολυμπιακοσ παναθηναικοσ ", norm("Ολυμπιακός - Παναθηναϊκός"))
        assertEquals(" premier league ארסנל 2 ", norm("Premier League: ארסנל 2"))
    }

    @Test fun `vowel marks and letter variants don't matter`() {
        assertEquals(norm("שלום"), norm("שָׁלוֹם"))
        assertEquals(norm("الاهلي"), norm("الأَهْلِـي"))
        assertEquals(norm("مكابي حيفا"), norm("مکابی حيفا"))
        assertEquals(norm("3"), norm("٣"))
    }

    @Test fun `words written onto the front of a Hebrew or Arabic name`() {
        assertTrue(finds("המשחק של ארסנל בפרמייר ליג", "ארסנל"))
        assertTrue(finds("המשחק של ארסנל בפרמייר ליג", "פרמייר ליג"))
        assertTrue(finds("ליברפול וארסנל", "ארסנל"))
        assertTrue(finds("مباراة الأهلي والزمالك", "الزمالك"))
        assertTrue(finds("مباراة للأهلي", "الأهلي"))
        assertTrue(finds("مباراة بالقاهرة", "القاهرة"))
        // Only those: the end of an unrelated word is not the name.
        assertFalse(finds("קסארסנל", "ארסנל"))
        assertFalse(finds("ארסנלים", "ארסנל"))
        // Latin names take no prefixes.
        assertFalse(finds("lArsenal", "Arsenal"))
    }

    @Test fun `writing without spaces is matched as a phrase`() {
        assertTrue(finds("足球直播阿森纳对切尔西", "阿森纳"))
        assertTrue(finds("サッカー アーセナル対チェルシー", "アーセナル"))
        assertFalse(finds("阿纳森", "阿森纳"))
    }

    @Test fun `the guide word lookups see through a prefix`() {
        val words = SportsGuideWords(listOf("ארסנל", "الأهلي".let { norm(it).trim() }))
        assertEquals(hashSetOf("ארסנל"), words.matched(norm("המשחק וארסנל"), " "))
        assertEquals(hashSetOf("الاهلي"), words.matched(norm("مباراة للأهلي"), " "))
        assertTrue(hasAnySportsGuideWord(norm("צפו בארסנל"), " ", mapOf("ארסנל" to listOf("ארסנל"))))
    }

    @Test fun `quick and full clean-up agree on mixed text`() {
        SportsCatalog.folds
        val alphabet = " aAé&.-'0ארשָוּ׳־اأَةىـ٣،абйЁΣςά́한が阿ーก่ดक्षिᴸᴵ🏈"
        val random = java.util.Random(426)
        repeat(20_000) {
            val text = String(CharArray(random.nextInt(24)) { alphabet[random.nextInt(alphabet.length)] })
            assertEquals(text, fullCleanUp(text), norm(text))
        }
    }

    private fun fullCleanUp(text: String): String {
        val method = SportsCatalog::class.java.getDeclaredMethod("fullNorm", String::class.java).apply { isAccessible = true }
        return method.invoke(SportsCatalog, SportsCatalog.joinInitials(text)) as String
    }
}
