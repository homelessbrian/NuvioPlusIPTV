package com.nuvio.tv.livetv.res

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Translated texts that were escaped twice show quotation marks, backslashes or "\n" that aren't in the English. */
class TranslatedTextEscapesTest {
    private val res = listOf("src/main/res", "src/full/res", "../music-tv/res", "../optional-videos/res", "../vpn-android/src/main/res").map(::File)

    private fun texts(file: File): Map<String, List<String>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        return (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
            .filter { it.tagName == "string" || it.tagName == "plurals" }
            .associate { entry ->
                val items = entry.getElementsByTagName("item")
                entry.getAttribute("name") to
                    if (entry.tagName == "string") listOf(entry.textContent) else (0 until items.length).map { items.item(it).textContent }
            }
    }

    private fun quoted(text: String) = text.length > 4 && text.startsWith(MARK) && text.endsWith(MARK)

    private fun marks(text: String) = text.split(MARK).size - 1

    private fun escapedTwice(english: List<String>, text: String): Boolean {
        val backslashes = english.none { "\\\\" in it } && listOf("\\\\\"", "\\\\'", "\\\\n").any { it in text }
        val aroundAll = quoted(text) && english.none(::quoted) && (marks(text) == 2 || english.any { marks(text) == marks(it) + 2 })
        return backslashes || aroundAll
    }

    /** A mark that opens but never closes, or a backslash at the very end, where the closing mark was lost. */
    private fun unfinished(english: List<String>, text: String): Boolean =
        text.takeLastWhile { it == '\\' }.length % 2 == 1 ||
            marks(text) % 2 == 1 && english.none { marks(it) % 2 == 1 }

    @Test fun translationsAreEscapedOnce() {
        var checked = 0
        val wrong = res.flatMap { folder ->
            val english = File(folder, "values").listFiles { f -> f.extension == "xml" }.orEmpty()
                .map(::texts).fold(emptyMap<String, List<String>>()) { all, one -> all + one }
            folder.listFiles { f -> f.name.startsWith("values-") }.orEmpty().flatMap { language ->
                language.listFiles { f -> f.extension == "xml" }.orEmpty().flatMap { file ->
                    texts(file).filter { (name, texts) ->
                        checked++
                        english[name]?.let { source -> texts.any { escapedTwice(source, it) || unfinished(source, it) } } == true
                    }.map { "${language.name}/${file.name}: ${it.key}" }
                }
            }
        }
        assertTrue("No translations found", checked > 1000)
        assertEquals("${wrong.size} texts are escaped wrongly", emptyList<String>(), wrong.take(20))
    }

    private companion object {
        const val MARK = "\\\""
    }
}
