package com.nuvio.tv.livetv.sports

/** Projects the supported single-table leagues as if each visible live score were final. */
internal object SportsLiveStandings {
    // Allow for a late kickoff, stoppages and a slow provider table update.
    private const val RECENT_FIXTURE_MS = 6 * 60 * 60_000L

    private enum class LeagueRules(val clubs: Int) {
        PREMIER_LEAGUE(20), BUNDESLIGA(18), EREDIVISIE(18)
    }

    private fun rules(leagueId: String): LeagueRules? = when (leagueId) {
        "soccer/eng.1" -> LeagueRules.PREMIER_LEAGUE
        "soccer/ger.1" -> LeagueRules.BUNDESLIGA
        "soccer/ned.1" -> LeagueRules.EREDIVISIE
        else -> null
    }

    fun supports(leagueId: String): Boolean = rules(leagueId) != null

    /**
     * [events] includes the season's finished fixtures and the league's live fixtures. Recent
     * scores and phases must come from the same score-delay view as the game page. A visible
     * recent final that exactly accounts for both clubs' records may still be pending on the
     * official table. Other discrepancies suppress the projection until the feeds agree.
     */
    fun project(official: Standings, events: List<SportsEvent>, nowMs: Long = System.currentTimeMillis()): Standings? {
        val rules = rules(official.leagueId) ?: return null
        if (official.kind != StandingsKind.TABLE || official.source != "ESPN") return null
        val group = official.groups.singleOrNull() ?: return null
        if (group.parent != null || group.rows.size != rules.clubs) return null

        val fixtures = events.filter { event ->
            event.leagueId == official.leagueId && event.source == EventSource.ESPN &&
                (event.state == GameState.LIVE || event.state == GameState.POST)
        }
        if (fixtures.none { it.state == GameState.LIVE }) return null

        val maxGames = 2 * (rules.clubs - 1)
        val clubs = group.rows.map { Club.read(it, maxGames) ?: return null }
        val teams = clubs.associateBy { it.row.id }
        if (teams.size != clubs.size) return null

        val seen = HashMap<String, Match>()
        val pairings = HashSet<Pair<String, String>>()
        val finals = HashMap<String, Record>()
        val live = HashMap<String, Score>()
        val recentFinals = ArrayList<Match>()
        for (fixture in fixtures) {
            val id = fixture.espnId?.takeIf { it.isNotBlank() } ?: return null
            val match = Match.read(fixture) ?: return null
            val previous = seen.putIfAbsent(id, match)
            if (previous != null) {
                if (previous != match) return null
                continue
            }
            if (match.homeId !in teams || match.awayId !in teams ||
                !pairings.add(match.homeId to match.awayId)
            ) return null

            val homeScore = match.homeScore
            val awayScore = match.awayScore
            if (match.live) {
                if (live.put(match.homeId, homeScore) != null || live.put(match.awayId, awayScore) != null) return null
            } else {
                finals[match.homeId] = (finals[match.homeId] ?: Record()).plus(homeScore)
                finals[match.awayId] = (finals[match.awayId] ?: Record()).plus(awayScore)
                if (match.startMs in (nowMs - RECENT_FIXTURE_MS)..nowMs) recentFinals += match
            }
        }

        val pendingFinals = HashMap<String, Score>()
        for (match in recentFinals) {
            if (teams.getValue(match.homeId).record.plus(match.homeScore) != finals[match.homeId] ||
                teams.getValue(match.awayId).record.plus(match.awayScore) != finals[match.awayId]
            ) continue
            if (pendingFinals.put(match.homeId, match.homeScore) != null ||
                pendingFinals.put(match.awayId, match.awayScore) != null
            ) return null
        }
        val reconciled = clubs.map { club ->
            val id = club.row.id
            val updated = pendingFinals[id]?.let { club.withScore(it) } ?: club
            if (updated.record != (finals[id] ?: Record()) || updated.record.played > maxGames) return null
            val score = live[id]
            if (score == null) updated else {
                if (updated.record.played == maxGames) return null
                updated.withScore(score)
            }
        }

        val tableOrder = compareByDescending<Club> { it.points }
            .thenBy { if (rules == LeagueRules.EREDIVISIE) it.record.pointsDropped else 0 }
            .thenByDescending { it.record.goalDifference }
            .thenByDescending { it.record.goalsFor }
        val sorted = reconciled.sortedBy { it.row.pos }.sortedWith(tableOrder)
        // The in-season Premier League shares exact ties. The Dutch and German leagues have
        // further rules for such ties. Keep those clubs level in the provisional table.
        var rank = 1
        val projected = sorted.mapIndexed { index, club ->
            if (index > 0 && tableOrder.compare(sorted[index - 1], club) != 0) rank = index + 1
            club.toRow(rank)
        }
        return official.copy(groups = listOf(group.copy(rows = projected)))
    }

    private data class Score(val forGoals: Int, val againstGoals: Int) {
        val points: Int get() = when {
            forGoals > againstGoals -> 3
            forGoals == againstGoals -> 1
            else -> 0
        }
    }

    private data class Match(
        val homeId: String,
        val awayId: String,
        val homeGoals: Int,
        val awayGoals: Int,
        val live: Boolean,
        val startMs: Long
    ) {
        val homeScore get() = Score(homeGoals, awayGoals)
        val awayScore get() = Score(awayGoals, homeGoals)

        companion object {
            fun read(fixture: SportsEvent): Match? {
                val home = fixture.home ?: return null
                val away = fixture.away ?: return null
                if (home.team.id == away.team.id || !home.home || away.home) return null
                return Match(
                    home.team.id,
                    away.team.id,
                    home.score?.toIntOrNull()?.takeIf { it in 0..100 } ?: return null,
                    away.score?.toIntOrNull()?.takeIf { it in 0..100 } ?: return null,
                    fixture.state == GameState.LIVE,
                    fixture.startMs
                )
            }
        }
    }

    private data class Record(
        val wins: Int = 0,
        val draws: Int = 0,
        val losses: Int = 0,
        val goalsFor: Int = 0,
        val goalsAgainst: Int = 0
    ) {
        val played: Int get() = wins + draws + losses
        val goalDifference: Int get() = goalsFor - goalsAgainst
        val pointsDropped: Int get() = 2 * draws + 3 * losses

        fun plus(score: Score): Record = Record(
            wins = wins + if (score.points == 3) 1 else 0,
            draws = draws + if (score.points == 1) 1 else 0,
            losses = losses + if (score.points == 0) 1 else 0,
            goalsFor = goalsFor + score.forGoals,
            goalsAgainst = goalsAgainst + score.againstGoals
        )
    }

    private data class Club(val row: StandingsRow, val record: Record, val points: Int) {
        fun withScore(score: Score): Club = copy(record = record.plus(score), points = points + score.points)

        fun toRow(rank: Int): StandingsRow = row.copy(
            pos = rank,
            values = row.values + mapOf(
                "gamesPlayed" to record.played.toString(),
                "wins" to record.wins.toString(),
                "ties" to record.draws.toString(),
                "losses" to record.losses.toString(),
                "pointsFor" to record.goalsFor.toString(),
                "pointsAgainst" to record.goalsAgainst.toString(),
                "pointDifferential" to record.goalDifference.toString(),
                "points" to points.toString()
            ),
            zone = null,
            change = null,
            sortValue = points * 1000.0 + record.goalDifference
        )

        companion object {
            fun read(row: StandingsRow, maxGames: Int): Club? {
                if (row.id.isBlank() || row.athlete) return null
                fun stat(key: String): Int? = row.values[key]?.trim()?.replace('−', '-')?.toIntOrNull()
                val record = Record(
                    wins = stat("wins")?.takeIf { it in 0..maxGames } ?: return null,
                    draws = stat("ties")?.takeIf { it in 0..maxGames } ?: return null,
                    losses = stat("losses")?.takeIf { it in 0..maxGames } ?: return null,
                    goalsFor = stat("pointsFor")?.takeIf { it in 0..(100 * maxGames) } ?: return null,
                    goalsAgainst = stat("pointsAgainst")?.takeIf { it in 0..(100 * maxGames) } ?: return null
                )
                if (record.played > maxGames || stat("gamesPlayed") != record.played ||
                    stat("pointDifferential") != record.goalDifference
                ) return null
                // Points can differ from 3W + D after a provider-recorded points deduction.
                val points = stat("points")?.takeIf { it in (-1000)..(3 * maxGames) } ?: return null
                return Club(row, record, points)
            }
        }
    }
}
