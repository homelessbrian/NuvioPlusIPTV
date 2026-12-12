package com.nuvio.tv.livetv.sports

import android.content.Context

/**
 * League logos through the same provider chain as the teams (see [SportsLogoResolver.resolveLeague]): the hand-checked
 * overrides, the footylogos competition index, TheSportsDB's league badges, and ESPN's own logo last.
 */
internal object LeagueLogoResolver {
    suspend fun resolve(ctx: Context, leagueId: String, leagueName: String, feedLogo: String?): String? =
        SportsLogoResolver.resolveLeague(ctx, leagueId, leagueName, feedLogo)
}
