package com.nuvio.tv.livetv.model

import com.nuvio.tv.domain.model.normalizeLanguageCode
import java.text.Normalizer
import java.util.Locale

/** A guide-only view. Changing a filter never rewrites the playlist or hidden channels. */
internal data class GuideChannelFilters(
    val language: String = "",
    val includeUnknown: Boolean = true,
    val listings: GuideListings = GuideListings.ALL
) {
    val active: Boolean get() = language.isNotEmpty() || listings != GuideListings.ALL

    fun matchesLanguage(name: String, group: String, declaredLanguage: String? = null): Boolean {
        if (language.isEmpty()) return true
        val languages = GuideChannelLanguages.forFeed(name, group, declaredLanguage)
        return if (language == GuideChannelLanguages.UNKNOWN) languages.isEmpty()
        else language in languages || (languages.isEmpty() && includeUnknown)
    }
}

internal enum class GuideListings { ALL, AVAILABLE, MISSING, PLACEHOLDER }

/** Explicit provider labels are evidence of language. A country or competition name is not. */
internal object GuideChannelLanguages {
    const val UNKNOWN = "unknown"

    private val aliases = mapOf(
        "en" to listOf("en", "eng", "english", "english audio", "english commentary"),
        "es" to listOf("spa", "spanish", "espanol", "castellano", "espanol latino", "latino", "latinoamerica", "deportes"),
        "fr" to listOf("fra", "fre", "french", "francais"),
        "de" to listOf("deu", "ger", "german", "deutsch"),
        "it" to listOf("ita", "italian", "italiano"),
        "pt" to listOf("por", "portuguese", "portugues", "portugues brasileiro"),
        "nl" to listOf("nld", "dut", "dutch", "nederlands"),
        "pl" to listOf("pol", "polish", "polski"),
        "tr" to listOf("tur", "turkish", "turkce"),
        "ar" to listOf("ara", "arabic"),
        "ru" to listOf("rus", "russian", "русский"),
        "hi" to listOf("hin", "hindi", "हिन्दी"),
        "te" to listOf("tel", "telugu", "తెలుగు"),
        "zh" to listOf("zho", "chi", "chinese", "mandarin", "cantonese"),
        "ja" to listOf("jpn", "japanese"),
        "ko" to listOf("kor", "korean")
    )
    private val codeForLabel = aliases.flatMap { (code, names) -> names.map { it to code } }.toMap()
    val codes: Set<String> get() = aliases.keys
    private val isoLanguages = Locale.getISOLanguages().toHashSet()
    private val languageTag = Regex("""[a-z]{2,3}(?:-[a-z0-9]{2,8})*""")

    private val bracketTag = Regex("""[\[(]([^\])]{2,32})[\])]""")
    private val explicitTag = Regex("""\b(?:lang(?:uage)?|audio)\s*[:=]\s*([\p{L}-]+)""")
    private val marks = Regex("""\p{M}+""")
    private val inSpanish = Regex("""\ben\s+espanol\b""")
    private val inEnglish = Regex("""\bin\s+english\b""")
    private val labelBoundary = Regex("""[:|/·]""")
    private val datedSuffix = Regex("""\s*\(\d{4}-\d{2}-\d{2}[^)]*\)\s*$""")

    fun forFeed(name: String, group: String, declaredLanguage: String? = null): Set<String> =
        declaredLanguage?.take(256)?.split(',', ';', '/', '|')?.mapNotNullTo(HashSet(), ::declaredCode).orEmpty()
            .ifEmpty { evidence(name.take(512)) }.ifEmpty { evidence(group.take(256)) }

    private fun declaredCode(value: String): String? {
        val raw = fold(value.trim()).replace('_', '-')
        return codeForLabel[raw] ?: normalizeLanguageCode(
            if (languageTag.matches(raw)) raw.substringBefore('-') else raw
        )?.takeIf { it in isoLanguages }
    }

    private fun evidence(label: String): Set<String> = buildSet {
        fun lookup(raw: String) {
            val text = raw.trim().lowercase(Locale.ROOT)
            val folded = fold(text)
            (codeForLabel[text] ?: codeForLabel[folded]
                ?: normalizeLanguageCode(folded)?.takeIf { folded.length > 3 && it in isoLanguages })?.let { add(it) }
        }
        // Only whole segments, such as ": English" and "| Español |". A show called
        // "English Football League" is a competition name, not a track label.
        labelBoundary.split(label.replace(datedSuffix, "")).forEach(::lookup)
        bracketTag.findAll(label).forEach { lookup(it.groupValues[1]) }
        val text = fold(label)
        explicitTag.findAll(text).forEach {
            declaredCode(it.groupValues[1])?.let { code -> add(code) }
        }
        if (inSpanish.containsMatchIn(text)) add("es")
        if (inEnglish.containsMatchIn(text)) add("en")
    }

    private fun fold(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")
}
