package com.nuvio.tv.livetv.sports

import java.lang.Character.UnicodeScript
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * What teams and competitions are called in other alphabets, for guides written in them. Only the
 * languages the person's guide (or channel list, or device) uses are loaded. The team names come
 * from Wikidata (CC0): one file per language, `sport<TAB>English name<TAB>names<TAB>shared names`.
 */
internal class SportsForeignNames private constructor(val languages: List<String>) {

    /** Names that are enough with the other team's, and ones that aren't (two teams share them). */
    fun team(team: TeamInfo, league: League): Pair<List<String>, List<String>> {
        if (languages.isEmpty() || league.schoolNames) return NOTHING
        val strong = LinkedHashSet<String>()
        val weak = LinkedHashSet<String>()
        val name = SportsCatalog.norm(team.fullName).trim()
        val key = sportKey(league.sport) + "|" + name
        for (language in languages) {
            teams(language)[key]?.let { strong += it.first; weak += it.second }
        }
        if (league.national) strong += country(name)
        weak.removeAll(strong)
        return strong.toList() to weak.toList()
    }

    fun league(id: String): List<String> = languages.flatMap { leagues(it)[id].orEmpty() }.distinct()

    /**
     * The guide words of the sports with no score schedule (darts, snooker...) in the other languages, longest
     * first: a title naming rugby league in one of them names rugby too.
     */
    fun guideWords(leagues: List<League>): List<Pair<String, League>> =
        leagues.filter { it.guideOnly }.flatMap { l -> league(l.id).map { it to l } }.sortedByDescending { it.first.length }

    private fun country(english: String): List<String> {
        UK_NATIONS[english]?.let { names -> return languages.mapNotNull { names[it] }.map(::clean).filter { it.isNotEmpty() } }
        val code = countryCodes[english] ?: return emptyList()
        return languages.map { clean(Locale("", code).getDisplayCountry(Locale(it))) }
            .filter { it.length >= 2 && it.any(SportsScripts::isForeign) }.distinct()
    }

    companion object {
        val NONE = SportsForeignNames(emptyList())
        private val NOTHING = emptyList<String>() to emptyList<String>()

        /**
         * Adds the alphabets [text] has a word in: three letters in a row, or two where words are that short.
         * One stray letter (a Greek one in a quality tag, say) is not a word.
         */
        fun scriptsIn(text: String, into: MutableSet<UnicodeScript>) {
            var last: UnicodeScript? = null
            var run = 0
            for (c in text) {
                if (c.code < 0x370 || c.isSurrogate()) { last = null; continue }
                val script = UnicodeScript.of(c.code)
                run = if (script == last) run + 1 else 1
                last = script
                if (run == (if (script in SHORT_WORDS) 2 else 3)) into += script
            }
        }

        /** [seen]: the alphabets of the guide and channel names; [device]: the device's language. */
        fun of(seen: Set<UnicodeScript>, device: String = Locale.getDefault().language): SportsForeignNames {
            val languages = LinkedHashSet<String>()
            // Java still calls Hebrew "iw" on some devices.
            val own = if (device == "iw") "he" else device
            if (LANGUAGES.values.any { own in it }) languages += own
            for ((script, names) in LANGUAGES) if (script in seen) languages += names
            return if (languages.isEmpty()) NONE else SportsForeignNames(languages.toList())
        }

        /** [of] for the alphabets [texts] are written in. */
        fun reading(texts: Sequence<String>, device: String = Locale.getDefault().language): SportsForeignNames {
            val seen = HashSet<UnicodeScript>()
            texts.forEach { scriptsIn(it, seen) }
            return of(seen, device)
        }

        private val SHORT_WORDS = setOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.HANGUL)

        private val LANGUAGES: Map<UnicodeScript, List<String>> = mapOf(
            UnicodeScript.HEBREW to listOf("he"),
            UnicodeScript.ARABIC to listOf("ar", "fa"),
            UnicodeScript.CYRILLIC to listOf("ru", "uk", "bg", "sr"),
            UnicodeScript.GREEK to listOf("el"),
            UnicodeScript.HAN to listOf("zh", "ja"),
            UnicodeScript.HIRAGANA to listOf("ja"),
            UnicodeScript.KATAKANA to listOf("ja"),
            UnicodeScript.HANGUL to listOf("ko"),
            UnicodeScript.THAI to listOf("th"),
            UnicodeScript.GEORGIAN to listOf("ka"),
            UnicodeScript.ARMENIAN to listOf("hy"),
            UnicodeScript.DEVANAGARI to listOf("hi"),
        )

        private fun sportKey(sport: Sport): String = when (sport) {
            Sport.FOOTBALL -> "soccer"
            Sport.AMERICAN_FOOTBALL -> "football"
            Sport.AUSSIE_RULES -> "australian-football"
            else -> sport.name.lowercase(Locale.ROOT)
        }

        private fun clean(name: String) = SportsCatalog.norm(name).trim()

        private val teamFiles = ConcurrentHashMap<String, Map<String, Pair<List<String>, List<String>>>>()
        private val leagueFiles = ConcurrentHashMap<String, Map<String, List<String>>>()

        private fun lines(file: String): List<String> =
            SportsForeignNames::class.java.getResourceAsStream("/sports-names/$file")
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readLines() }.orEmpty()

        private fun names(column: String?): List<String> =
            column.orEmpty().split('|').map(::clean).filter { it.length >= 2 }.distinct()

        private fun teams(language: String) = teamFiles.getOrPut(language) {
            val out = HashMap<String, Pair<List<String>, List<String>>>()
            for (line in lines("$language.tsv")) {
                val columns = line.split('\t')
                if (columns.size < 3) continue
                out[columns[0] + "|" + clean(columns[1])] = names(columns[2]) to names(columns.getOrNull(3))
            }
            out
        }

        private fun leagues(language: String) = leagueFiles.getOrPut(language) {
            lines("leagues-$language.tsv").mapNotNull { line ->
                val columns = line.split('\t')
                if (columns.size < 2) null else columns[0] to names(columns[1])
            }.toMap()
        }

        private val countryCodes: Map<String, String> by lazy {
            val out = HashMap<String, String>()
            for (code in Locale.getISOCountries()) out[clean(Locale("", code).getDisplayCountry(Locale.ENGLISH))] = code
            // What the score schedules call them, where Java's name differs.
            mapOf("usa" to "US", "south korea" to "KR", "north korea" to "KP", "ivory coast" to "CI", "turkiye" to "TR",
                "turkey" to "TR", "czechia" to "CZ", "czech republic" to "CZ", "bosnia herzegovina" to "BA",
                "cape verde" to "CV", "dr congo" to "CD", "congo dr" to "CD", "china pr" to "CN", "hong kong" to "HK")
                .forEach { (name, code) -> out[name] = code }
            out
        }

        /** The home nations aren't countries to Java. */
        private val UK_NATIONS: Map<String, Map<String, String>> = mapOf(
            "england" to mapOf("he" to "אנגליה", "ar" to "إنجلترا", "fa" to "انگلیس", "ru" to "Англия", "uk" to "Англія",
                "bg" to "Англия", "sr" to "Енглеска", "el" to "Αγγλία", "zh" to "英格兰", "ja" to "イングランド",
                "ko" to "잉글랜드", "th" to "อังกฤษ", "ka" to "ინგლისი", "hy" to "Անգլիա", "hi" to "इंग्लैंड"),
            "scotland" to mapOf("he" to "סקוטלנד", "ar" to "اسكتلندا", "fa" to "اسکاتلند", "ru" to "Шотландия",
                "uk" to "Шотландія", "bg" to "Шотландия", "sr" to "Шкотска", "el" to "Σκωτία", "zh" to "苏格兰",
                "ja" to "スコットランド", "ko" to "스코틀랜드", "th" to "สกอตแลนด์", "ka" to "შოტლანდია", "hy" to "Շոտլանդիա",
                "hi" to "स्कॉटलैंड"),
            "wales" to mapOf("he" to "ויילס", "ar" to "ويلز", "fa" to "ولز", "ru" to "Уэльс", "uk" to "Уельс",
                "bg" to "Уелс", "sr" to "Велс", "el" to "Ουαλία", "zh" to "威尔士", "ja" to "ウェールズ", "ko" to "웨일스",
                "th" to "เวลส์", "ka" to "უელსი", "hy" to "Ուելս", "hi" to "वेल्स"),
        )
    }
}
