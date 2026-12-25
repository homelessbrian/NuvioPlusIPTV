package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.sports.SportsCatalog.hasWord
import com.nuvio.tv.livetv.sports.SportsCatalog.norm
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * US college teams as guides and event channels write them. ESPN says "Fairleigh Dickinson" where a channel says
 * "FDU", and "Western Michigan" where it says "W. Michigan": every spelling counts, and a longer name that only
 * contains the school's ("Indiana State" for Indiana) doesn't.
 */
internal object SportsSchools {
    /** Every way [team] is written, cleaned up by [norm]. Its mascot alone ("Knights") isn't one of them. */
    fun names(team: TeamInfo): Set<String> = names.getOrPut(Triple(team.location, team.name, team.fullName)) {
        val out = LinkedHashSet<String>()
        listOfNotNull(team.location, team.name.takeUnless { isMascot(team) }).forEach { out += spellings(it) }
        out.toList().forEach { name -> SAME[name]?.forEach { out += spellings(it) } }
        out
    }
    // Every search asks again for the same few hundred teams.
    private val names = ConcurrentHashMap<Triple<String?, String, String>, Set<String>>()
    private val longer = ConcurrentHashMap<List<String>, List<String>>()

    /** ESPN's short name is the mascot when the feed has no short school name ("Knights" of "Fairleigh Dickinson Knights"). */
    private fun isMascot(team: TeamInfo): Boolean {
        val short = norm(team.name).trim()
        return short != norm(team.location.orEmpty()).trim() && norm(team.fullName).trim().endsWith(" $short")
    }

    /** Other schools whose names contain one of [own]: a title naming one of these isn't naming this school. */
    fun longerNames(own: List<String>): List<String> = longer.getOrPut(own) {
        val states = own.filterNot { it.endsWith(" state") || it.endsWith(" st") }.flatMap { listOf("$it state", "$it st") }
        (states + LONGER.filter { l -> own.any { hasWord(" $l ", it) } }) - own.toSet()
    }

    /** One written name and its usual variations: "St." and "State", "Saint" and "St.", "W." and "Western", with and without the apostrophe. */
    internal fun spellings(name: String): Set<String> {
        val out = LinkedHashSet<String>()
        out += norm(name).trim()
        if (name.any { it in APOSTROPHES }) out += norm(name.filterNot { it in APOSTROPHES }).trim()
        fun also(change: (String) -> String?) = out.toList().forEach { n -> change(n)?.let(out::add) }
        also { n -> if (n.endsWith(" state")) n.removeSuffix("ate") else if (n.endsWith(" st")) n + "ate" else null }
        also { n -> if (n.startsWith("saint ")) "st " + n.removePrefix("saint ") else if (n.startsWith("st ")) "saint " + n.removePrefix("st ") else null }
        also { n -> n.substringBefore(' ').takeIf { it in DIRECTIONS && it != n }?.let { d -> d.take(1) + n.removePrefix(d) } }
        also { n -> if (" a and m" in n) n.replace(" a and m", " a m") else null }
        also { n -> if (" a m" in n) n.replace(" a m", " am") else null }
        out.removeAll { it.length < 3 }
        return out
    }

    // ------------------------------------------------------------------ whose game, which sport, which day

    /** "(W)" and "(M)" in a title or channel name, in words: a bare "w" would read as "W. Michigan". */
    fun sayWhose(raw: String): String =
        if ('(' !in raw && '[' !in raw) raw else raw.replace(WOMEN_TAG, " Women's ").replace(MEN_TAG, " Men's ")

    /** [text] (from [norm]) says it's the other half of the school's programme, or another sport: "Hockey: Michigan at Penn State". */
    fun otherContest(league: League, text: String): Boolean {
        val name = norm(league.name)
        val women = WOMEN.any { hasWord(text, it) }
        val men = MEN.any { hasWord(text, it) }
        if (women != men) {
            val ours = league.women || hasWord(name, "women s")
            if (if (women) !ours && hasWord(name, "men s") else ours) return true
        }
        val sport = SPORTS.firstOrNull { hasWord(name, it) } ?: return false
        // Field hockey isn't hockey.
        val own = if (sport == "hockey") text.replace(" field hockey ", " ") else text
        return !hasWord(own, sport) && SPORTS.any { it != sport && hasWord(text, it) }
    }

    /**
     * A channel's name ([nn], from [norm]) carries a date and it isn't the game's: yesterday's name on a channel, or
     * the next game between the same two teams. The name's own time zone when it says Eastern, else any likely one.
     */
    fun namesAnotherDay(nn: String, startMs: Long): Boolean {
        val words = nn.trim().split(' ')
        val dates = ArrayList<Pair<Int, Int>>(2)
        for (i in words.indices) {
            val month = MONTHS.indexOf(words[i].take(3)) + 1
            if (month == 0 || (words[i].length > 3 && words[i] !in LONG_MONTHS)) continue
            listOfNotNull(words.getOrNull(i - 1), words.getOrNull(i + 1)).forEach { d ->
                d.removeSuffix("st").removeSuffix("nd").removeSuffix("rd").removeSuffix("th")
                    .takeIf { it.length in 1..2 }?.toIntOrNull()?.takeIf { it in 1..31 }?.let { dates += month to it }
            }
        }
        if (dates.isEmpty()) return false
        val zones = if (words.any { it == "et" || it == "est" || it == "edt" }) listOf(EASTERN)
            else listOf(EASTERN, ZoneId.of("UTC"), ZoneId.systemDefault())
        val at = Instant.ofEpochMilli(startMs)
        return zones.none { z -> at.atZone(z).let { it.monthValue to it.dayOfMonth } in dates }
    }

    private val EASTERN: ZoneId = ZoneId.of("America/New_York")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val LONG_MONTHS = setOf("january", "february", "march", "april", "june", "july", "august", "sept", "september",
        "october", "november", "december")

    private const val APOSTROPHES = "'’‘ʻ`"
    private val DIRECTIONS = setOf("western", "eastern", "northern", "southern", "central", "north", "south", "east", "west")
    private val WOMEN_TAG = Regex("""[(\[]\s*(?:w|women|women'?s)\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val MEN_TAG = Regex("""[(\[]\s*(?:m|men|men'?s)\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val WOMEN = listOf("women s", "womens", "women", "wbb", "ncaaw")
    private val MEN = listOf("men s", "mens", "men", "mbb", "ncaam")
    /** College sports, the longer names first ("field hockey" isn't hockey). */
    private val SPORTS = listOf("field hockey", "hockey", "basketball", "football", "soccer", "baseball", "softball", "volleyball",
        "lacrosse", "wrestling", "gymnastics", "water polo", "swimming", "tennis")

    /** Names for the same school that no rule in [spellings] gets from one another. */
    private val SAME: Map<String, List<String>> = listOf(
        "Fairleigh Dickinson, FDU", "Connecticut, UConn", "Massachusetts, UMass", "Mississippi, Ole Miss", "Pittsburgh, Pitt",
        "California, Cal", "USC, Southern California, Southern Cal", "SMU, Southern Methodist", "TCU, Texas Christian",
        "BYU, Brigham Young", "LSU, Louisiana State", "UCF, Central Florida", "VCU, Virginia Commonwealth", "UNLV, Nevada Las Vegas",
        "UTEP, Texas El Paso", "UTSA, Texas San Antonio, UT San Antonio", "UAB, Alabama Birmingham", "UIC, Illinois Chicago",
        "UT Arlington, Texas Arlington, UTA", "UT Martin, Tennessee Martin", "UT Rio Grande Valley, Texas Rio Grande Valley, UTRGV",
        "NC State, North Carolina State", "North Carolina, UNC", "UNC Wilmington, UNCW, North Carolina Wilmington",
        "UNC Greensboro, UNCG, North Carolina Greensboro", "UNC Asheville, UNCA, North Carolina Asheville", "Charlotte, UNC Charlotte",
        "Florida Atlantic, FAU", "Florida International, FIU", "Florida Gulf Coast, FGCU", "South Florida, USF",
        "East Tennessee State, ETSU", "Middle Tennessee, Middle Tennessee State, MTSU", "Old Dominion, ODU", "James Madison, JMU",
        "George Mason, GMU", "West Virginia, WVU", "Virginia Tech, Va Tech", "Georgia Tech, Ga Tech", "App State, Appalachian State",
        "Louisiana, Louisiana Lafayette, UL Lafayette", "UL Monroe, Louisiana Monroe, ULM", "Southern Miss, Southern Mississippi",
        "Miami (OH), Miami Ohio", "Miami, Miami FL, Miami Florida", "Loyola Chicago, Loyola IL", "Loyola Maryland, Loyola MD",
        "Loyola Marymount, LMU", "Saint Louis, SLU", "Kansas City, UMKC, Missouri Kansas City", "SIU Edwardsville, SIUE",
        "Purdue Fort Wayne, PFW, IPFW", "IU Indianapolis, IU Indy, IUPUI", "Stephen F. Austin, SFA", "Sam Houston, Sam Houston State",
        "UC Santa Barbara, UCSB", "UC Riverside, UCR", "UC Irvine, UCI", "UC San Diego, UCSD", "Cal State Fullerton, CSU Fullerton, CSUF",
        "Cal State Northridge, CSU Northridge, CSUN", "Cal State Bakersfield, CSU Bakersfield, CSUB", "Hawai'i, Hawaii",
        "UMBC, Maryland Baltimore County", "Maryland Eastern Shore, UMES", "LIU, Long Island, Long Island University",
        "Boston University, Boston U", "Penn, Pennsylvania", "Central Connecticut, Central Connecticut State, CCSU",
        "Detroit Mercy, Detroit", "Green Bay, UW Green Bay, Wisconsin Green Bay", "Milwaukee, UW Milwaukee, Wisconsin Milwaukee",
        "Omaha, Nebraska Omaha", "Little Rock, Arkansas Little Rock, UALR", "Charleston, College of Charleston", "The Citadel, Citadel",
        "McNeese, McNeese State", "Nicholls, Nicholls State", "Grambling, Grambling State", "Army, Army West Point", "Seattle U, Seattle"
    ).map { it.split(", ") }.let { groups ->
        groups.flatMap { g -> g.map { norm(it).trim() to g } }.toMap()
    }

    /** School names that contain another school's ("... State" is added for every school in [longerNames]). */
    private val LONGER: Set<String> = listOf(
        "Western" to "Michigan, Kentucky, Illinois, Carolina, Washington, Connecticut, Colorado",
        "Eastern" to "Michigan, Kentucky, Illinois, Washington, Connecticut",
        "Northern" to "Michigan, Kentucky, Illinois, Iowa, Arizona, Colorado",
        "Southern" to "California, Cal, Illinois, Indiana, Utah, Mississippi, Methodist, Connecticut, New Hampshire, Miss",
        "Central" to "Michigan, Connecticut, Florida, Arkansas, Oklahoma, Washington, Missouri",
        "North" to "Florida, Texas, Alabama, Georgia", "South" to "Florida, Alabama", "East" to "Texas A&M, Tennessee, Tennessee State",
        "West" to "Virginia, Georgia, Florida, Alabama, Texas A&M", "Middle" to "Tennessee", "George" to "Washington",
        "Southeastern" to "Louisiana", "Southeast" to "Missouri, Missouri State", "Mount" to "St. Mary's", "St. Thomas" to "Minnesota, MN", "Loyola" to "Maryland",
        "Georgia, Texas, Charleston" to "Southern", "Sam" to "Houston", "Miami" to "Ohio, OH", "UC" to "San Diego",
        "Texas" to "Tech, Christian, Arlington, San Antonio, El Paso, Rio Grande Valley, A&M, Lutheran, Wesleyan",
        "Texas A&M" to "Corpus Christi, Commerce, Kingsville, International",
        "Florida" to "A&M, Atlantic, International, Gulf Coast, Tech", "Alabama" to "A&M, Birmingham, Huntsville",
        "North Carolina" to "A&T, Central, Wilmington, Greensboro, Asheville", "UNC" to "Wilmington, Greensboro, Asheville, Charlotte, Pembroke",
        "South Carolina" to "Upstate", "USC" to "Upstate, Aiken", "Virginia" to "Tech, Commonwealth, Military, Union, Wesleyan",
        "Georgia" to "Tech", "Tennessee" to "Tech, Martin, Chattanooga", "Michigan" to "Tech", "Utah" to "Valley, Tech",
        "Louisiana" to "Tech, Monroe, Lafayette", "Mississippi" to "Valley, College", "Missouri" to "Kansas City, S&T",
        "Arkansas" to "Little Rock, Pine Bluff, Fort Smith", "Maryland" to "Eastern Shore, Baltimore County", "Illinois" to "Chicago, Wesleyan",
        "Purdue" to "Fort Wayne, Northwest", "Kansas" to "City", "Kentucky" to "Wesleyan", "Wisconsin" to "Green Bay, Milwaukee, Parkside",
        "Minnesota" to "Duluth, Crookston", "Nebraska" to "Omaha, Kearney", "Colorado" to "College, Mesa", "Nevada" to "Las Vegas",
        "California" to "Baptist", "Cal" to "Poly, Baptist, State Fullerton, State Northridge, State Bakersfield",
        "Massachusetts, UMass" to "Lowell, Boston, Dartmouth", "Houston" to "Christian", "Washington" to "University", "Notre Dame" to "College"
    ).flatMapTo(HashSet()) { (first, rest) -> first.split(", ").flatMap { f -> rest.split(", ").flatMap { spellings("$f $it") } } }
}
