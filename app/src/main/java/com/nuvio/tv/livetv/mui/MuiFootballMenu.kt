package com.nuvio.tv.livetv.mui

/**
 * The curated football menu, edited here directly: every list is league ids from SportsCatalog. An id the catalogue
 * does not have is skipped, so the lists can hold ids a newer catalogue adds. All the football entries stay in the catalogue
 * (search, deep links, follows); this only decides what the Leagues page shows up front. Everything else is behind
 * "Show all competitions", grouped by country.
 */
internal object FootballMenu {
    /** Quick access, in this order. */
    val TOP = listOf(
        "soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1",
        "soccer/uefa.champions", "soccer/uefa.europa", "soccer/uefa.europa.conf",
        "soccer/alg.1", "soccer/caf.nations", "soccer/ksa.1", "soccer/usa.1",
    )

    val CLUB_CUPS = listOf(
        "soccer/uefa.champions", "soccer/uefa.europa", "soccer/uefa.europa.conf", "soccer/uefa.super_cup",
        "soccer/fifa.cwc", "soccer/caf.champions", "soccer/caf.confed", "soccer/conmebol.libertadores",
    )

    /** National team tournaments; the World Cup qualifiers (every "fifa.worldq.*" the catalogue has) follow them. */
    val NATIONAL_TOURNAMENTS = listOf(
        "soccer/fifa.world", "soccer/uefa.euro", "soccer/uefa.nations", "soccer/caf.nations", "soccer/conmebol.america",
    )
    const val QUALIFIER_PREFIX = "soccer/fifa.worldq"

    /** Top domestic leagues and cups, nested by country (the country's key is the code in the league id). */
    val DOMESTIC: List<Pair<String, List<String>>> = listOf(
        "eng" to listOf("soccer/eng.1", "soccer/eng.2", "soccer/eng.fa", "soccer/eng.league_cup"),
        "esp" to listOf("soccer/esp.1", "soccer/esp.2", "soccer/esp.copa_del_rey", "soccer/esp.super_cup"),
        "ita" to listOf("soccer/ita.1", "soccer/ita.2", "soccer/ita.coppa_italia", "soccer/ita.super_cup"),
        "ger" to listOf("soccer/ger.1", "soccer/ger.2", "soccer/ger.dfb_pokal", "soccer/ger.super_cup"),
        "fra" to listOf("soccer/fra.1", "soccer/fra.2", "soccer/fra.coupe_de_france"),
        "por" to listOf("soccer/por.1", "soccer/por.taca.portugal"),
        "ned" to listOf("soccer/ned.1", "soccer/ned.cup"),
        "sco" to listOf("soccer/sco.1", "soccer/sco.2", "soccer/sco.tennents", "soccer/sco.cis"),
        "alg" to listOf("soccer/alg.1"),
        "ksa" to listOf("soccer/ksa.1", "soccer/ksa.kings.cup"),
        "bra" to listOf("soccer/bra.1", "soccer/bra.2", "soccer/bra.copa_do_brazil"),
        "arg" to listOf("soccer/arg.1", "soccer/arg.copa"),
    )

    val WOMEN = listOf("soccer/fifa.wwc", "soccer/uefa.wchampions", "soccer/eng.w.1", "soccer/usa.nwsl", "soccer/esp.w.1")
}
