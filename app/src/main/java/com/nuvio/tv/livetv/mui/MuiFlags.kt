package com.nuvio.tv.livetv.mui

import java.text.Normalizer
import java.util.Locale

// Made once: making a pattern is slow, and these were made again on every call.
private val CODE_THEN_DASH = Regex("^([A-Z]{2,3})[-_ ]")

/**
 * Which flag a category or channel title gets.
 *
 * Rules (from the design):
 *  1. The text before the first "|", "-", "–", "—" or ":" is looked at first ("FR | Sport", "DZ - beIN").
 *  2. A two-letter code counts only in capitals and only when it is a country ("DE", "UK"). Codes
 *     that are also languages or labels (AR, EN, CA, TV, HD...) are ignored.
 *  3. Country names count in English, French, Spanish, German and Arabic, upper or lower case,
 *     with or without accents ("Algérie", "المغرب", "Türkiye").
 *  4. International / World / Global / 4K / Sports titles with no country get a globe.
 *  5. Anything else gets no icon at all (never a guess).
 */
internal object MuiFlags {
    /** Returned for "no country, but worldwide": the screen draws a globe. */
    const val GLOBE = "*globe"

    private val cache = HashMap<String, String?>()

    fun detect(title: String): String? = synchronized(cache) {
        if (cache.containsKey(title)) cache[title] else compute(title).also { cache[title] = it }
    }

    private val notCodes = setOf(
        "AR", "EN", "CA", "TV", "HD", "SD", "FM", "AM", "PM", "AI", "XX", "VIP", "PPV", "UHD", "FHD", "HEVC", "VOD",
        "ON", "OR", "SO", "TO", "MY", "ME", "AS", "AT", "IS", "BY", "GO", "IF", "OF", "UP", "US2", "EU", "LQ", "SQ"
    )
    // Capital-letter codes that are not ISO codes but mean a country.
    private val codeAliases = mapOf("UK" to "gb", "EL" to "gr", "GB" to "gb", "UAE" to "ae", "USA" to "us", "KSA" to "sa", "EPL" to "gb")

    private val iso2: Set<String> by lazy { Locale.getISOCountries().toHashSet() }
    private val iso3: Map<String, String> by lazy {
        Locale.getISOCountries().mapNotNull { c ->
            runCatching { Locale("", c).isO3Country to c }.getOrNull()
        }.toMap()
    }

    private val worldWords = setOf("international", "world", "worldwide", "global", "4k", "sport", "sports", "internacional", "monde", "mundo")

    private fun fold(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(n.length)
        for (ch in n) {
            val t = Character.getType(ch)
            if (t == Character.NON_SPACING_MARK.toInt() || t == Character.ENCLOSING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()) continue
            sb.append(
                when (ch) {
                    'أ', 'إ', 'آ' -> 'ا'
                    'ى' -> 'ي'
                    'ة' -> 'ه'
                    'ـ' -> ' '
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    private val names: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (code in Locale.getISOCountries()) {
            for (lang in listOf(Locale.ENGLISH, Locale.FRENCH, Locale("es"), Locale.GERMAN)) {
                val name = runCatching { Locale("", code).getDisplayCountry(lang) }.getOrDefault("")
                if (name.isNotBlank() && name != code && '(' !in name && name.length > 2) m[fold(name).lowercase()] = code.lowercase()
            }
        }
        fun add(code: String, vararg words: String) { for (w in words) m[fold(w).lowercase()] = code }
        add("us", "usa", "america", "united states of america", "etats unis", "estados unidos", "american")
        add("gb", "uk", "britain", "great britain", "british", "england", "scotland", "wales", "northern ireland", "royaume uni", "reino unido", "grossbritannien")
        add("tr", "turkey", "turkiye", "turkish", "turquie", "turquia", "turkei", "تركيا", "ترکیه")
        add("cz", "czech republic", "czechia", "czech")
        add("ae", "uae", "emirates", "united arab emirates", "emirati", "الامارات", "الإمارات")
        add("nl", "holland", "dutch", "netherland", "pays bas", "paises bajos", "niederlande", "nederland")
        add("kr", "korea", "south korea", "korean", "coree du sud")
        add("kp", "north korea")
        add("ci", "ivory coast", "cote d ivoire", "ivorian")
        add("hk", "hong kong")
        add("ru", "russia", "russian", "russie", "rusia", "russland")
        add("fr", "france", "french", "francia", "frankreich", "فرنسا")
        add("es", "spain", "espana", "espagne", "spanien", "اسبانيا", "إسبانيا")
        add("de", "germany", "german", "allemagne", "alemania", "deutschland", "المانيا", "ألمانيا")
        add("it", "italy", "italian", "italie", "italia", "italien", "ايطاليا", "إيطاليا")
        add("pt", "portugal", "portuguese", "portugais", "البرتغال")
        add("br", "brazil", "brasil", "bresil", "brazilian", "البرازيل")
        add("be", "belgium", "belgique", "belgica", "belgian", "belgien", "بلجيكا")
        add("ch", "switzerland", "suisse", "suiza", "swiss", "schweiz", "سويسرا")
        add("ma", "morocco", "maroc", "marruecos", "moroccan", "marokko", "المغرب")
        add("dz", "algeria", "algerie", "argelia", "algerian", "algerien", "الجزائر")
        add("tn", "tunisia", "tunisie", "tunez", "tunisian", "tunesien", "تونس")
        add("eg", "egypt", "egypte", "egipto", "egyptian", "agypten", "مصر")
        add("ly", "libya", "libye", "libyan", "libia", "ليبيا")
        add("sa", "saudi arabia", "saudi", "arabie saoudite", "arabia saudita", "السعودية", "المملكة العربية السعودية")
        add("qa", "qatar", "qatari", "katar", "قطر")
        add("kw", "kuwait", "kuwaiti", "koweit", "الكويت")
        add("bh", "bahrain", "bahraini", "bahrein", "البحرين")
        add("om", "oman", "omani", "عمان", "سلطنة عمان")
        add("iq", "iraq", "iraqi", "irak", "العراق")
        add("sy", "syria", "syrian", "syrie", "siria", "سوريا", "سورية")
        add("lb", "lebanon", "lebanese", "liban", "libano", "لبنان")
        add("jo", "jordan", "jordanian", "jordanie", "الاردن", "الأردن")
        add("ps", "palestine", "palestinian", "فلسطين")
        add("ye", "yemen", "yemeni", "اليمن")
        add("sd", "sudan", "sudanese", "soudan", "السودان")
        add("mr", "mauritania", "mauritanie", "موريتانيا")
        add("so", "somalia", "somali", "الصومال")
        add("ir", "iran", "iranian", "ايران", "إيران")
        add("il", "israel", "israeli")
        add("in", "india", "indian", "inde", "الهند")
        add("pk", "pakistan", "pakistani", "باكستان")
        add("pl", "poland", "polish", "pologne", "polonia", "polen", "polska")
        add("ro", "romania", "romanian", "roumanie", "rumania", "rumanien")
        add("gr", "greece", "greek", "grece", "grecia", "griechenland")
        add("se", "sweden", "swedish", "suede", "suecia", "schweden")
        add("no", "norway", "norwegian", "norvege", "noruega", "norwegen")
        add("dk", "denmark", "danish", "danemark", "dinamarca", "danemark")
        add("fi", "finland", "finnish", "finlande", "finlandia")
        add("ie", "ireland", "irish", "irlande", "irlanda", "irland")
        add("at", "austria", "austrian", "autriche", "osterreich")
        add("ca", "canada", "canadian", "كندا")
        add("mx", "mexico", "mexican", "mexique")
        add("ar", "argentina", "argentine", "argentinian")
        add("au", "australia", "australian", "australie")
        add("za", "south africa", "afrique du sud", "sudafrica")
        add("xk", "kosovo")
        add("cn", "china", "chinese", "chine")
        add("jp", "japan", "japanese", "japon")
        // Leagues that name their country by being played there.
        add("es", "la liga", "laliga")
        add("it", "serie a", "serie b", "calcio")
        add("de", "bundesliga")
        add("fr", "ligue", "ligue 1", "ligue 2")
        add("gb", "premier league", "efl")
        add("nl", "eredivisie")
        add("pt", "primeira liga", "liga portugal")
        add("tr", "super lig")
        // Words that are a language or a common word more than a country are left out on purpose:
        // "english", "spanish", "arabic", "arab", "latino", "africa", "asia", "europe".
        for (w in listOf("english", "spanish", "arabic", "arab", "persian", "latino", "africa", "asia", "europe")) m.remove(w)
        m
    }

    private val splitter = Regex("\\s*[|–—:•·/]+\\s*|\\s+-\\s+|\\s+_\\s+")
    private val wordSplit = Regex("[^\\p{L}\\p{N}]+")

    private fun codeOf(token: String): String? {
        val t = token.trim()
        if (t.length !in 2..3 || t != t.uppercase() || !t.all { it in 'A'..'Z' }) return null
        if (t in notCodes) return null
        codeAliases[t]?.let { return it }
        if (t.length == 2) return if (t in iso2) t.lowercase() else null
        return iso3[t]?.lowercase()
    }

    private fun nameIn(text: String): String? {
        // "RUSSIA2" and "Ligue1" mean Russia and Ligue: numbers stuck to a word are dropped.
        val words = fold(text).lowercase().split(wordSplit).map { w -> if (w.any { it.isLetter() }) w.trimEnd { it.isDigit() } else w }.filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        for (n in 3 downTo 1) {
            for (i in 0..(words.size - n)) {
                names[words.subList(i, i + n).joinToString(" ")]?.let { return it }
            }
        }
        return null
    }

    private fun compute(title: String): String? {
        val raw = title.trim()
        if (raw.isEmpty()) return null
        val parts = raw.split(splitter).map { it.trim() }.filter { it.isNotEmpty() }
        val first = parts.firstOrNull() ?: return null
        // 1. The prefix: "FR", "UK", "DZ", "FR-TF1" (code then dash), or a country name.
        codeOf(first)?.let { return it }
        CODE_THEN_DASH.find(first)?.let { codeOf(it.groupValues[1])?.let { c -> return c } }
        nameIn(first)?.let { return it }
        // 2. The other parts: a name, or a lone capital code ("Sports | DZ").
        for (p in parts.drop(1)) {
            nameIn(p)?.let { return it }
            codeOf(p)?.let { return it }
        }
        // 3. Worldwide / sports titles with no country.
        val words = fold(raw).lowercase().split(wordSplit).filter { it.isNotEmpty() }
        if (words.any { it in worldWords }) return GLOBE
        return null
    }
}
