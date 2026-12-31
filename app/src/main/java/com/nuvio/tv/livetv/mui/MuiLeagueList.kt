package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.Sport

// Made once: making a pattern is slow, and these were made again on every call.
private val CUP_WORDS = Regex("(?i)\\b(cup|copa|coupe|pokal|coppa|taca|taça|trophy|shield|supercopa|super cup|supercup|reina|charity)\\b")

/*
 * The leagues page, restructured:
 *   1. Top leagues first, in priority order.
 *   2. Men's and women's competitions never mixed: men's first, women's in their own part.
 *   3. The rest by country, with the country's leagues and its cups inside it.
 *   4. A country flag to the left of every league and competition name (the Live TV channel list's flag style).
 * The flags are the bundled round flags (assets/flags): England and Scotland have their own, Champions League and
 * Europa League (and every UEFA competition) carry the European Union flag, other confederations a globe.
 */

/** The country (or confederation) a league belongs to: a display name and its flag file ("gb-eng", "eu"), null flag = globe. */
internal class LeagueOrigin(val key: String, val label: String, val flag: String?)

private val COUNTRIES: Map<String, Pair<String, String>> = mapOf(
    "eng" to ("England" to "gb-eng"), "sco" to ("Scotland" to "gb-sct"), "esp" to ("Spain" to "es"), "ita" to ("Italy" to "it"),
    "ger" to ("Germany" to "de"), "fra" to ("France" to "fr"), "ned" to ("Netherlands" to "nl"), "por" to ("Portugal" to "pt"),
    "bel" to ("Belgium" to "be"), "tur" to ("Türkiye" to "tr"), "gre" to ("Greece" to "gr"), "aut" to ("Austria" to "at"),
    "den" to ("Denmark" to "dk"), "swe" to ("Sweden" to "se"), "nor" to ("Norway" to "no"), "rus" to ("Russia" to "ru"),
    "ksa" to ("Saudi Arabia" to "sa"), "bra" to ("Brazil" to "br"), "arg" to ("Argentina" to "ar"), "col" to ("Colombia" to "co"),
    "chi" to ("Chile" to "cl"), "per" to ("Peru" to "pe"), "par" to ("Paraguay" to "py"), "uru" to ("Uruguay" to "uy"),
    "ecu" to ("Ecuador" to "ec"), "bol" to ("Bolivia" to "bo"), "ven" to ("Venezuela" to "ve"), "mex" to ("Mexico" to "mx"),
    "gua" to ("Guatemala" to "gt"), "hon" to ("Honduras" to "hn"), "crc" to ("Costa Rica" to "cr"), "slv" to ("El Salvador" to "sv"),
    "usa" to ("United States" to "us"), "jpn" to ("Japan" to "jp"), "chn" to ("China" to "cn"), "ind" to ("India" to "in"),
    "aus" to ("Australia" to "au"), "can" to ("Canada" to "ca"), "rsa" to ("South Africa" to "za"), "alg" to ("Algeria" to "dz"),
    "mar" to ("Morocco" to "ma"),
)

/** Country groups in this order first; every other country follows alphabetically. */
private val COUNTRY_PRIORITY = listOf("eng", "esp", "ita", "ger", "fra", "por", "ned", "usa", "alg", "bra", "arg", "sco", "tur", "bel", "mex", "ksa")

/** The top leagues, in priority order (only those the catalogue has are shown). */
internal val MuiTopFootball = listOf(
    "soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1",
    "soccer/uefa.champions", "soccer/uefa.europa", "soccer/uefa.europa.conf",
    "soccer/alg.1", "soccer/caf.nations", "soccer/usa.1",
)

private val US_LEAGUE = Regex("(^|/)(nfl|nba|wnba|mlb|nhl|mls|college|womens-college|mens-college|ncaa|xfl|usfl)", RegexOption.IGNORE_CASE)

/** Basketball outside the US, by league id. */
private val BASKETBALL_ORIGINS = mapOf(
    "basketball/nbl" to LeagueOrigin("aus", "Australia", "au"),
    "tsdb/4546" to LeagueOrigin("uefa", "Europe", "eu"), // EuroLeague
    "tsdb/4547" to LeagueOrigin("uefa", "Europe", "eu"), // EuroCup
    "tsdb/4408" to LeagueOrigin("esp", "Spain", "es"), // Liga ACB
)

internal fun leagueOrigin(l: League): LeagueOrigin {
    val id = l.id
    BASKETBALL_ORIGINS[id]?.let { return it }
    if (l.sport == Sport.FOOTBALL && id.startsWith("soccer/")) {
        val code = id.removePrefix("soccer/").substringBefore('.')
        COUNTRIES[code]?.let { (name, flag) -> return LeagueOrigin(code, name, flag) }
        return when (code) {
            "uefa" -> LeagueOrigin("uefa", "Europe", "eu")
            "conmebol" -> LeagueOrigin("conmebol", "South America", null)
            "concacaf" -> LeagueOrigin("concacaf", "North and Central America", null)
            "caf" -> LeagueOrigin("caf", "Africa", null)
            "afc" -> LeagueOrigin("afc", "Asia", null)
            else -> LeagueOrigin("world", "International", null)
        }
    }
    if (US_LEAGUE.containsMatchIn(id)) return LeagueOrigin("usa", "United States", "us")
    return LeagueOrigin("other", "", null)
}

private fun isCup(l: League): Boolean =
    CUP_WORDS.containsMatchIn(l.name)

/** A women's competition. The leagues that come with the data don't say so: CONCACAF's W Champions Cup is named here. */
private fun isWomens(l: League): Boolean = l.women || l.id == "tsdb/5640"

private class CountryBlock(val origin: LeagueOrigin, val leagues: List<League>, val cups: List<League>)

internal fun MuiCountryRank(key: String): Int =
    COUNTRY_PRIORITY.indexOf(key).let { i -> if (i >= 0) i else if (key == "other") 950 else if (key in setOf("uefa", "conmebol", "concacaf", "caf", "afc", "world")) 900 else 100 }

private fun countryBlocks(list: List<League>): List<CountryBlock> =
    list.groupBy { leagueOrigin(it).key }.map { (_, ls) ->
        val o = leagueOrigin(ls.first())
        CountryBlock(o, ls.filter { !isCup(it) }, ls.filter { isCup(it) })
    }.sortedWith(compareBy(
        { b -> MuiCountryRank(b.origin.key) },
        { b -> b.origin.label },
    ))

@Composable
private fun LeagueRowFlag(origin: LeagueOrigin, size: androidx.compose.ui.unit.Dp) {
    if (origin.flag != null) MuiFlag(origin.flag, size) else MuiGlobe(size)
}

@Composable
private fun LeagueNameRow(l: League, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val origin = remember(l.id) { leagueOrigin(l) }
    MuiFocusBox(modifier, shape = RoundedCornerShape(16.dp), scale = 1f, onLong = onLong, onClick = onClick) { _ ->
        Row(
            Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(16.dp)).background(Mui.Card).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeagueRowFlag(origin, 28.dp)
            Spacer(Modifier.width(14.dp))
            MuiText(l.name, size = 19, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        }
    }
}

private const val COLUMNS = 3

/** Flat grid rows of [COLUMNS] leagues; the last row is padded so the columns line up. */
private fun androidx.compose.foundation.lazy.LazyListScope.leagueGrid(prefix: String, list: List<League>, grid: MuiGridRows, count: MuiRowCount, onMenu: (League) -> Unit, onOpen: (League) -> Unit) {
    list.chunked(COLUMNS).forEach { row ->
        val at = count.next()
        item(key = "$prefix:${row.first().id}") {
            Row(Modifier.fillMaxWidth().padding(end = 48.dp, top = 2.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEachIndexed { col, l -> LeagueNameRow(l, Modifier.weight(1f).muiGridCell(grid, at, col, row.size), onLong = { onMenu(l) }) { onOpen(l) } }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.countrySection(
    prefix: String, blocks: List<CountryBlock>, grid: MuiGridRows, count: MuiRowCount, onMenu: (League) -> Unit, onOpen: (League) -> Unit,
) {
    blocks.forEach { b ->
        item(key = "$prefix:c:${b.origin.key}") {
            Row(Modifier.padding(top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (b.origin.label.isNotEmpty()) {
                    LeagueRowFlag(b.origin, 26.dp)
                    Spacer(Modifier.width(12.dp))
                    MuiText(b.origin.label, size = 20, strong = true)
                } else MuiText(stringResource(R.string.iptv_od_other), size = 20, strong = true)
            }
        }
        if (b.leagues.isNotEmpty() && b.cups.isNotEmpty()) item(key = "$prefix:${b.origin.key}:L") { MuiText(stringResource(R.string.home_rows_leagues_heading), size = 15, weight = FontWeight.SemiBold, color = Mui.Dim, modifier = Modifier.padding(bottom = 2.dp)) }
        leagueGrid("$prefix:${b.origin.key}:l", b.leagues, grid, count, onMenu, onOpen)
        if (b.leagues.isNotEmpty() && b.cups.isNotEmpty()) item(key = "$prefix:${b.origin.key}:C") { MuiText(stringResource(R.string.mui_cups), size = 15, weight = FontWeight.SemiBold, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) }
        leagueGrid("$prefix:${b.origin.key}:c", b.cups, grid, count, onMenu, onOpen)
    }
}

@Composable
private fun SubHeading(text: String) {
    MuiText(text, size = 17, color = Mui.Dim, strong = false, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}

@Composable
private fun Heading(text: String, hint: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(text, size = 24, strong = true, modifier = Modifier.weight(1f, fill = false))
        if (hint != null) {
            Spacer(Modifier.weight(1f))
            MuiText(hint, size = 16, color = Mui.Dim)
        }
    }
}

/**
 * The page. [bySport]: the leagues per sport in the region's order (as before). Football gets the full structure
 * (top leagues, men's by country, women's by country); every other sport lists its men's then its women's competitions,
 * with the flag of its country where it has one.
 */
@Composable
internal fun MuiLeagueList(
    bySport: List<Pair<Sport, List<League>>>,
    single: Boolean,
    onMenu: (League) -> Unit,
    onOpen: (League) -> Unit,
) {
    var showAll by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val grid = rememberMuiGridRows()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
        val count = MuiRowCount()
        bySport.forEachIndexed { si, (sport, all) ->
            item(key = "s:${sport.name}") {
                val sportName = androidx.compose.ui.res.stringResource(sport.labelRes)
                val title = if (single) stringResource(R.string.mui_all_sport_leagues, sportName) else sportName
                Row(Modifier.fillMaxWidth().padding(top = if (si == 0) 2.dp else 22.dp, bottom = 2.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    MuiText(title, size = 28, strong = true, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.weight(1f))
                    if (si == 0) MuiText(stringResource(R.string.mui_league_hold_ok), size = 16, color = Mui.Dim)
                }
            }
            val men = all.filter { !it.women }
            val women = all.filter { it.women }
            if (sport == Sport.FOOTBALL) {
                // The curated menu first (FootballMenu); every other football competition is behind "Show all competitions".
                val byId = all.associateBy { it.id }
                fun pick(ids: List<String>) = ids.mapNotNull { byId[it] }
                val top = pick(FootballMenu.TOP)
                if (top.isNotEmpty()) { item(key = "top:h") { Heading(stringResource(R.string.mui_top_leagues)) }; leagueGrid("top", top, grid, count, onMenu, onOpen) }
                val clubCups = pick(FootballMenu.CLUB_CUPS)
                val national = pick(FootballMenu.NATIONAL_TOURNAMENTS) + all.filter { it.id.startsWith(FootballMenu.QUALIFIER_PREFIX) && !it.women }
                if (clubCups.isNotEmpty() || national.isNotEmpty()) {
                    item(key = "intl:h") { Heading(stringResource(R.string.mui_international_cups)) }
                    if (clubCups.isNotEmpty()) { item(key = "intl:club") { SubHeading(stringResource(R.string.mui_club_cups)) }; leagueGrid("club", clubCups, grid, count, onMenu, onOpen) }
                    if (national.isNotEmpty()) { item(key = "intl:nat") { SubHeading(stringResource(R.string.mui_national_tournaments)) }; leagueGrid("nat", national, grid, count, onMenu, onOpen) }
                }
                val domestic = FootballMenu.DOMESTIC.mapNotNull { (code, ids) -> pick(ids).takeIf { it.isNotEmpty() }?.let { code to it } }
                if (domestic.isNotEmpty()) {
                    item(key = "dom:h") { Heading(stringResource(R.string.mui_top_domestic)) }
                    countrySection("dom", domestic.map { (code, ls) -> val o = leagueOrigin(ls.first()); CountryBlock(o, ls.filter { !isCup(it) }, ls.filter { isCup(it) }) }, grid, count, onMenu, onOpen)
                }
                val women = pick(FootballMenu.WOMEN)
                if (women.isNotEmpty()) { item(key = "women:h") { Heading(stringResource(R.string.mui_womens_football)) }; leagueGrid("women", women, grid, count, onMenu, onOpen) }
                // Lower tiers and everything else: one toggle at the bottom, then the full list by country (men's, then women's).
                val toggleAt = count.next()
                item(key = "all:toggle") {
                    Row(Modifier.padding(top = 22.dp, bottom = 6.dp)) {
                        MuiPill(stringResource(if (showAll) R.string.mui_hide_all_competitions else R.string.mui_show_all_competitions), showAll, modifier = Modifier.muiGridCell(grid, toggleAt, 0, 1), onClick = { showAll = !showAll })
                    }
                }
                if (showAll) {
                    val shown = top.toSet() + clubCups + national + domestic.flatMap { it.second } + women
                    val rest = all.filter { it !in shown }
                    val men = rest.filter { !isWomens(it) }
                    val womenRest = rest.filter { isWomens(it) }
                    if (men.isNotEmpty()) { item(key = "men:h") { Heading(stringResource(R.string.mui_all_mens_competitions)) }; countrySection("men", countryBlocks(men), grid, count, onMenu, onOpen) }
                    if (womenRest.isNotEmpty()) { item(key = "womenall:h") { Heading(stringResource(R.string.mui_all_womens_competitions)) }; countrySection("womenall", countryBlocks(womenRest), grid, count, onMenu, onOpen) }
                }
            } else {
                if (men.isNotEmpty()) {
                    if (women.isNotEmpty()) item(key = "${sport.name}:men:h") { Heading(stringResource(R.string.mui_mens_competitions)) }
                    leagueGrid("${sport.name}:m", men, grid, count, onMenu, onOpen)
                }
                if (women.isNotEmpty()) {
                    item(key = "${sport.name}:women:h") { Heading(stringResource(R.string.mui_womens_competitions)) }
                    leagueGrid("${sport.name}:w", women, grid, count, onMenu, onOpen)
                }
            }
        }
    }
}
