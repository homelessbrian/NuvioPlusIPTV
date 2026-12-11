package com.nuvio.tv.livetv.sports

/**
 * League logos checked by hand (each image was opened and looked at), used instead of what the feeds carry, because
 * the feeds are wrong for them: ESPN has only a generic ball for most rugby leagues and TheSportsDB's Ligue 1
 * badge is a solid blue block. These leagues are shown with their own artwork and colours, never tinted white.
 *
 * Nothing here is bundled: every address is the logo's own host. The Wikimedia files are public domain or
 * Creative Commons licensed; the TheSportsDB entries use its free key.
 */
internal object SportsLeagueLogos {
    private const val WIKI = "https://commons.wikimedia.org/wiki/Special:FilePath/"

    /** One league's look from assets/league-logos-final.json: the logo address, white or original, and the disc colours. */
    class Cfg(val url: String, val makeWhite: Boolean, val isWhiteDisc: Boolean, val bg: Int, val bg2: Int)

    @Volatile private var config: Map<String, Cfg> = emptyMap()
    @Volatile private var installed = false

    /** Reads the bundled league configuration once (the owner-curated file is the primary source for every league). */
    fun install(ctx: android.content.Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val text = runCatching { java.io.File(ctx.filesDir, "league-logos-final.json").takeIf { it.exists() }?.readText() }.getOrNull()
                ?: runCatching { ctx.assets.open("league-logos-final.json").bufferedReader().use { it.readText() } }.getOrNull()
            val out = HashMap<String, Cfg>()
            runCatching {
                val root = org.json.JSONObject(text ?: "{}")
                for (k in root.keys()) {
                    val o = root.optJSONObject(k) ?: continue
                    fun col(n: String, d: Int) = runCatching { android.graphics.Color.parseColor(o.optString(n)) }.getOrDefault(d)
                    out[k] = Cfg(o.optString("url"), o.optBoolean("makeWhite"), o.optBoolean("isWhiteDisc"), col("bgHex", 0xFF2D2D2D.toInt()), col("bgHex2", 0xFF1E1E1E.toInt()))
                }
            }
            config = out
            installed = true
        }
    }

    fun cfg(leagueId: String): Cfg? = config[leagueId]

    /** Used when a league is not in the bundled file: the hand-checked addresses of the earlier versions. */
    private val FALLBACK: Map<String, String> = mapOf(
        "soccer/fra.1" to "https://r2.thesportsdb.com/images/media/league/logo/pp71fp1719637991.png",
        "soccer/ger.1" to "https://r2.thesportsdb.com/images/media/league/badge/teqh1b1679952008.png",
        "tennis/atp" to "https://r2.thesportsdb.com/images/media/league/badge/q7aej51769857150.png",
        "tennis/wta" to "https://r2.thesportsdb.com/images/media/league/logo/zo0s0r1783855031.png",
        "rugby/180659" to "https://a.espncdn.com/guid/3c68c9b2-7e7c-3a78-9f96-cb954d22809d/logos/default-dark.png",
        "rugby/17567" to WIKI + "2026%20Nations%20Championship%20Text%20Logo.svg?width=500",
        "rugby/270559" to WIKI + "Top%2014%20Logo.svg?width=500",
        "rugby/244293" to "https://upload.wikimedia.org/wikipedia/commons/2/21/The-Rugby-Championship-logo.jpg",
        "rugby/270555" to WIKI + "CurrieCuplogo.png?width=500",
        "rugby/242041" to "https://r2.thesportsdb.com/images/media/league/badge/alpxhe1675871443.png",
        "rugby/270557" to WIKI + "United%20Rugby%20Championship%20logo.png?width=500",
        "rugby/271937" to WIKI + "InvestecChampionsCupLogo.svg?width=500",
        "rugby/289262" to WIKI + "Major%20League%20Rugby%20wordmark.svg?width=900",
    )

    /** The league's own logo address: the bundled file first (when it has one), else the hand-checked table. Null: ask the resolver chain. */
    fun urlFor(leagueId: String): String? = config[leagueId]?.url?.takeIf { it.isNotBlank() } ?: FALLBACK[leagueId]

    /** The league is described by the bundled file (or the table), so its logo is drawn as configured, never cut out or tinted by guesswork. */
    fun showsOriginal(leagueId: String): Boolean = config.containsKey(leagueId) || leagueId in FALLBACK

    /** White artwork (a silhouette made white on its coloured disc) when the file says so. */
    fun makeWhite(leagueId: String): Boolean = config[leagueId]?.makeWhite ?: false

    /**
     * What the feed sends for a league is not always a logo: ESPN's default team logo, and the generic ball it gives most
     * rugby leagues. Those are not shown; the league's short name stands in.
     */
    fun feedLogoIsGeneric(leagueId: String, url: String? = null): Boolean =
        (leagueId.startsWith("rugby/") && showsOriginal(leagueId).not()) || (url?.contains("default-team-logo", ignoreCase = true) == true)
}
