package com.nuvio.tv.livetv.model

/**
 * Automatic channel-name cleanup (Settings > Live TV > Channel names > Automatic cleanup).
 *
 * Providers put a country or language label in front of or behind a channel's name: "NL: Ziggo Sport",
 * "|UK| Sky Sports", "[FR] Canal+", "ESPN (US)", "Sky Sports | UK", "★ DE ★ Sky", "Netherlands | Ziggo",
 * "ESPN US HD". This takes that label off and leaves the name. It only ever touches the very start or
 * very end of a name, and only when the label is a country/language code or a country name that is
 * set apart by a bracket or a separator (or, for codes that can never be a word, a plain space at the
 * end). So "US Open", "Italia 1", "France 24", "Canal+ Info", "Discovery" and "Sky Sports News" never
 * change, and a name is never emptied: if nothing real would be left, it is kept as it was.
 *
 * Pure Kotlin with no Android in it.
 */
internal object ChannelNameCleaner {

    // ISO 3166 alpha-2 codes, plus the language codes providers use as tags (EN, AR, ZH...).
    private val CODES_2 = listOf(
        "US", "UK", "GB", "CA", "AU", "NZ", "IE", "FR", "DE", "NL", "BE", "LU", "CH", "AT", "ES", "PT", "IT", "PL", "CZ",
        "SK", "HU", "RO", "BG", "GR", "TR", "RU", "UA", "RS", "HR", "SI", "BA", "MK", "AL", "ME", "LT", "LV", "EE", "FI",
        "SE", "NO", "DK", "IS", "IL", "AE", "SA", "EG", "MA", "DZ", "TN", "ZA", "NG", "KE", "IN", "PK", "BD", "LK", "NP",
        "CN", "JP", "KR", "TW", "HK", "SG", "MY", "TH", "VN", "ID", "PH", "BR", "AR", "MX", "CL", "CO", "PE", "VE", "UY",
        "AF", "IR", "IQ", "SY", "LB", "JO", "KW", "QA", "BH", "OM", "YE", "LY", "ET", "GH", "CM", "SN", "CI",
        "EN", "ZH", "HI", "UR", "FA", "EL", "CS", "SV", "DA", "NB", "SQ", "SR", "BS", "HY", "KA", "AZ", "KZ", "UZ",
        "EU", "LAT", "INT",
    )

    // ISO 3166 alpha-3 and the common sports-provider abbreviations.
    private val CODES_3 = listOf(
        "USA", "GBR", "GER", "DEU", "NED", "NLD", "BEL", "FRA", "ESP", "POR", "PRT", "ITA", "SWE", "NOR", "DEN", "DNK",
        "FIN", "POL", "TUR", "GRE", "GRC", "RUS", "CAN", "AUS", "BRA", "MEX", "ARG", "IND", "AUT", "SUI", "CHE", "IRL",
        "NZL", "ROU", "BGR", "HUN", "CZE", "SVK", "SRB", "HRV", "SVN", "ALB", "UKR", "ISR", "ARE", "SAU", "EGY", "MAR",
        "DZA", "TUN", "QAT", "KWT", "PAK", "CHN", "JPN", "KOR", "THA", "VNM", "IDN", "PHL", "MYS", "SGP", "COL", "CHL",
        "PER", "URU", "VEN", "ZAF", "NGA", "KEN", "IRN", "IRQ", "LBN", "JOR", "LUX", "ISL", "EST", "LVA", "LTU",
    )

    /** Countries and languages written out, only removed when set apart by a separator or brackets. */
    private val NAMES = listOf(
        "United States", "United Kingdom", "Great Britain", "Netherlands", "Nederland", "Holland", "Dutch", "Belgium",
        "Belgie", "Belgique", "Germany", "Deutschland", "German", "France", "French", "Francais", "Spain", "Espana",
        "Spanish", "Italy", "Italian", "Italiano", "Portugal", "Portuguese", "Poland", "Polska", "Polish", "Turkey",
        "Turkiye", "Turkish", "Greece", "Greek", "Russia", "Russian", "Arabic", "Arab", "Britain", "England", "Scotland",
        "Wales", "Ireland", "Canada", "Australia", "New Zealand", "Sweden", "Swedish", "Norway", "Norwegian", "Denmark",
        "Danish", "Finland", "Finnish", "Switzerland", "Austria", "Albania", "Albanian", "Romania", "Romanian",
        "Bulgaria", "Bulgarian", "Serbia", "Serbian", "Croatia", "Croatian", "Slovenia", "Hungary", "Hungarian",
        "Czech", "Slovakia", "Ukraine", "Ukrainian", "Israel", "Brazil", "Brasil", "Mexico", "Argentina", "Latino",
        "Latin America", "India", "Indian", "Pakistan", "Algeria", "Morocco", "Tunisia", "Egypt", "Saudi Arabia",
        "Qatar", "Emirates", "Africa", "Italia", "English", "USA", "UK",
    )

    /** Codes that are never a real word of a channel name: a plain space before them at the end is enough. */
    private val BARE_SAFE = setOf(
        "US", "UK", "GB", "CA", "AU", "NZ", "IE", "FR", "DE", "NL", "BE", "LU", "CH", "ES", "PT", "PL", "CZ", "SK", "HU",
        "RO", "BG", "GR", "TR", "RU", "UA", "USA", "GER", "NED", "FRA", "GBR", "DEU", "NLD", "ESP", "ITA", "POR", "PRT",
    )

    /** Codes that are also common words: never matched in lower or mixed case ("in", "it", "no", "me", "at"...). */
    private val WORDS = setOf("IN", "IT", "NO", "ME", "AT", "IS", "AL", "BE", "ID", "SI", "EL", "HI", "DA", "AR", "SV", "CO", "MA", "AZ", "KA", "SD", "OM", "PE", "ET", "CS")

    private const val OPEN = """[\[({｛【「《〔<]"""
    private const val CLOSE = """[\])}｝】」》〕>]"""
    /** Separators providers put between a label and the name. */
    private const val SEP = """[:|｜➤►»/·•★☆✦✧✪●◉~*]"""
    /** Decorations around a label ("★ NL ★"). */
    private const val DECOR = """[★☆✦✧✪●◉◆◇▪■□▶~*•·]"""
    private const val QUALITY = """(?:HD|FHD|UHD|SD|4K|8K|HEVC|H\.?26[45]|RAW|50FPS|60FPS|FPS|ᴴᴰ|ᶠᴴᴰ|ᵁᴴᴰ)"""

    private class Patterns(
        val prefixes: List<Regex>,
        val suffixes: List<Regex>,
        val bareSuffix: Regex,
        val beforeQuality: List<Regex>,
        val precheck: Regex,
    )

    private val p: Patterns by lazy {
        // Upper-case-only alternation (for bare/loose forms) and the case-insensitive one for delimited forms.
        val all = (CODES_3 + CODES_2).distinct().sortedByDescending { it.length }.joinToString("|")
        val safeAny = (CODES_3 + CODES_2.filter { it.uppercase() !in WORDS }).distinct().sortedByDescending { it.length }.joinToString("|")
        val names = NAMES.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val bare = BARE_SAFE.toList().sortedByDescending { it.length }.joinToString("|")
        // A label is a code (upper case always; any case when it is not also a word) or a country name (any case).
        val label = "(?:(?-i:$all)|(?i:$safeAny)|(?i:$names))"
        Patterns(
            prefixes = listOf(
                // "[NL] ESPN", "(NL) ESPN", "|NL| ESPN", "【NL】 ESPN", "<NL> ESPN", "[NL] - ESPN"
                Regex("""^\s*$OPEN\s*$label\s*$CLOSE\s*(?:$SEP+\s*|[-–—]+\s+)?"""),
                // "|NL| ESPN", "★NL★ ESPN"
                Regex("""^\s*$DECOR*\s*[|｜]\s*$label\s*[|｜]\s*$DECOR*\s*(?:[-–—]+\s+)?"""),
                Regex("""^\s*$DECOR+\s*$label\s*$DECOR+\s*(?:[-–—]+\s+)?"""),
                // "NL: ESPN", "NL | ESPN", "NL ➤ ESPN", "NL - ESPN", "NL :: ESPN" (a dash needs spaces: "US-Open" stays)
                Regex("""^\s*$label\s*(?:$SEP+|\s[-–—]+)\s+"""),
                // "NL:ESPN", "NL|ESPN"
                Regex("""^\s*$label$SEP+(?=\S)"""),
            ),
            suffixes = listOf(
                // "ESPN (NL)", "ESPN [NL]", "ESPN 【NL】"
                Regex("""\s*$OPEN\s*$label\s*$CLOSE\s*$"""),
                // "ESPN | NL", "ESPN - NL", "ESPN ➤ NL", "ESPN: NL", "ESPN |NL|"
                Regex("""\s*(?:$SEP+|\s[-–—]+)\s*$label\s*$SEP*\s*$"""),
                Regex("""\s*$DECOR+\s*$label\s*$DECOR*\s*$"""),
            ),
            // "ESPN NL": only for codes that are never a real word, and only in capitals.
            bareSuffix = Regex("""\s+(?-i:$bare)\s*$"""),
            // "ESPN US HD", "ESPN (NL) FHD", "ESPN | NL FHD": the label sits before a quality tag, which stays.
            beforeQuality = listOf(
                Regex("""\s*(?:$SEP+|\s[-–—]+)\s*$label(?=(?:\s+$QUALITY)+\s*$)"""),
                Regex("""\s*$OPEN\s*$label\s*$CLOSE(?=(?:\s+$QUALITY)+\s*$)"""),
                Regex("""\s+(?-i:$bare)(?=(?:\s+$QUALITY)+\s*$)"""),
            ),
            // Cheap test so the many names without any label cost almost nothing.
            precheck = Regex("""(?:(?<![\p{L}\p{N}])(?:$all|(?i:$names))(?![\p{L}\p{N}]))|(?i:\b(?:$safeAny)\b)"""),
        )
    }

    fun clean(name: String): String {
        if (name.length < 3) return name
        val t = name.trim()
        val pt = p
        if (!pt.precheck.containsMatchIn(t)) return name
        var out = t
        var guard = 0
        var changed = true
        while (changed && guard++ < 4) {
            changed = false
            for (r in pt.prefixes) {
                val c = r.replaceFirst(out, "").trim()
                if (c != out && hasRealName(c)) { out = c; changed = true }
            }
            for (r in pt.suffixes) {
                val c = r.replaceFirst(out, "").trim()
                if (c != out && hasRealName(c)) { out = c; changed = true }
            }
            for (r in pt.beforeQuality) {
                val c = r.replaceFirst(out, "").trim()
                if (c != out && hasRealName(c)) { out = c; changed = true }
            }
            val bareCut = pt.bareSuffix.replaceFirst(out, "").trim()
            if (bareCut != out && hasRealName(bareCut) && bareCut.length >= 3) { out = bareCut; changed = true }
        }
        return if (out == t) name else out
    }

    /** True when [s] still holds a real name: at least two letters or digits. */
    private fun hasRealName(s: String): Boolean = s.count { it.isLetterOrDigit() } >= 2
}
