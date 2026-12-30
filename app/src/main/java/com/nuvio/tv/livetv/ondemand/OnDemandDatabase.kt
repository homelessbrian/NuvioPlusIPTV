package com.nuvio.tv.livetv.ondemand

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class VodKind(val key: String) { MOVIE("movie"), SERIES("series") }

/**
 * What makes two catalog entries the same title: the TMDB id when there is one, otherwise the
 * name and year. Used to show each title once ("Merge duplicates").
 */
/** items.fl: a title in another language for sure (TMDB, subtitles, another script), or only guessed (its group or label). */
private const val FL_SURE = 1
private const val FL_GUESS = 2

private const val DUP_KEY = "CASE WHEN tmdb IS NOT NULL AND tmdb != '' THEN 't' || tmdb ELSE 'n' || norm || '|' || IFNULL(year, '') END"

/** How On Demand lists are sorted (the bar above the posters). */
enum class VodSort(val label: String) {
    DEFAULT("Provider's Order"),
    NAME_AZ("A–Z"),
    NAME_ZA("Z–A"),
    NEWEST("Newest Release"),
    OLDEST("Oldest Release"),
    RECENTLY_ADDED("Recently Added"),
    RATING("Highest Rated"),
    SHUFFLE("Shuffle");

    /**
     * The SQL order. Titles with no year (or no rating) go at the end, so they don't fill the
     * top. [seed] picks the Shuffle order, which stays the same while you scroll.
     */
    internal fun orderBy(fallback: String, seed: Long = 0): String = when (this) {
        DEFAULT -> fallback
        // Numbers and symbols sort before letters, so A–Z is #–Z and Z–A ends with them.
        NAME_AZ -> "norm ASC"
        NAME_ZA -> "norm DESC"
        NEWEST -> "year IS NULL, year DESC, added DESC"
        OLDEST -> "year IS NULL, year ASC, added ASC"
        RECENTLY_ADDED -> "added DESC"
        RATING -> "(rating IS NULL OR rating = '' OR CAST(rating AS REAL) <= 0), CAST(rating AS REAL) DESC, norm ASC"
        SHUFFLE -> "((rowid * 1103515245 + ${seed.coerceIn(1, 2_000_000_000)}) % 2147483647)"
    }

    companion object {
        /** A saved choice: "NAME_AZ", or "SHUFFLE:<seed>" (each pick of Shuffle is a new order). */
        fun parse(saved: String?): Pair<VodSort, Long>? {
            if (saved.isNullOrBlank()) return null
            val name = saved.substringBefore(':')
            val sort = entries.firstOrNull { it.name == name } ?: return null
            return sort to (saved.substringAfter(':', "").toLongOrNull() ?: 1L)
        }

        fun encode(sort: VodSort): String =
            if (sort == SHUFFLE) "SHUFFLE:" + (1L + kotlin.random.Random.nextLong(1_999_999_999L)) else sort.name
    }
}

/** One movie or series from a provider's On Demand catalog. */
data class VodItem(
    val playlistId: String,
    val kind: VodKind,
    /** stream_id for movies, series_id for series. */
    val id: String,
    val name: String,
    val icon: String?,
    val categoryId: String,
    /** Movies: the file type the provider serves (mp4, mkv…). */
    val ext: String?,
    val tmdbId: String?,
    val year: Int?,
    val rating: String?,
    val addedSec: Long,
    /** The provider's genres, as sent ("Action, Comedy"). Not every provider includes them. */
    val genre: String? = null,
    /** With duplicates merged: how many copies of this title there are (qualities, providers). */
    val copies: Int = 1,
    val stalkerRef: com.nuvio.stalker.StalkerStreamRef? = null,
    val stalkerSeriesVariant: String? = null,
    val providerPlot: String? = null,
    val providerDurationSeconds: Long? = null,
    /** Tidy View's genres ([TidyGenres] bits), null until they're worked out. */
    val tidyGenres: Int? = null
) {
    val uid: String get() = "${kind.key}:$playlistId:$id"
}

/** Tidy View's genre folders and Other, and Trending-first order (see [OnDemandDatabase.items]). */
data class TidyFilter(
    /** Only titles in any of these [TidyGenres] (0 = any). */
    val genreMask: Int = 0,
    /** Only titles in none of them ("Other"). */
    val other: Boolean = false,
    /** This week's trending titles first, in TMDB's order, then the rest in the sort asked for. */
    val trendFirst: Boolean = false,
    /**
     * The Adult folder: titles in the adult groups [adultGroups] (uids, "movie:<playlist>:<id>"),
     * plus adult titles in other groups when [adultTitles]. Every other Tidy View list leaves
     * adult titles out.
     */
    val adult: Boolean = false,
    val adultGroups: Set<String> = emptySet(),
    val adultTitles: Boolean = false
)

/** An episode listed in an M3U playlist (series built from the playlist's own entries). */
data class M3uEpisodeRow(
    val series: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val url: String,
    val image: String?
)

data class VodCategory(
    val playlistId: String,
    val kind: VodKind,
    val id: String,
    val name: String,
    val count: Int
) {
    /** Also the key used for hiding and locking ("movie:<playlist>:<category>"). */
    val uid: String get() = "${kind.key}:$playlistId:$id"
}

/**
 * On-device index of every provider's movies and series. Providers can list 100,000+ titles,
 * which would be far too much to keep in memory, so they live in a small SQLite database and
 * are read a page at a time.
 */
@Singleton
class OnDemandDatabase @Inject constructor(@ApplicationContext private val appContext: Context) :
    SQLiteOpenHelper(appContext, "livetv_on_demand.db", null, 14) {

    private val browseCache = VodBrowseCache()

    /** Keep only the mutation/version bookkeeping under the cache monitor, never SQLite I/O. */
    private inline fun <T> mutateBrowseCache(affectedClause: String? = null, block: () -> T): T {
        browseCache.beginMutation()
        return try { block() } finally { browseCache.endMutation(affectedClause) }
    }

    private inline fun browseTransaction(db: SQLiteDatabase, affectedClause: String? = null, block: () -> Unit) =
        mutateBrowseCache(affectedClause) {
            db.beginTransaction()
            try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
        }

    init {
        // Browsing On Demand doesn't wait while an import or genre lookup is writing.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE items (
                pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL,
                name TEXT NOT NULL, norm TEXT NOT NULL, icon TEXT, cat TEXT NOT NULL,
                ext TEXT, tmdb TEXT, year INTEGER, rating TEXT, added INTEGER NOT NULL DEFAULT 0,
                genre TEXT, h INTEGER, stalker_ref TEXT, stalker_variant TEXT, provider_plot TEXT, provider_duration INTEGER,
                fl INTEGER, tg INTEGER, tr INTEGER, ad INTEGER,
                PRIMARY KEY (pl, kind, id))"""
        )
        createTidyGenreTable(db)
        db.execSQL("CREATE INDEX items_cat ON items(kind, pl, cat)")
        db.execSQL("CREATE INDEX items_norm ON items(kind, norm)")
        db.execSQL("CREATE INDEX items_tmdb ON items(kind, tmdb)")
        db.execSQL("CREATE INDEX items_added ON items(kind, added)")
        createPosterTable(db)
        createPrefixTable(db)
        createPosterFixTable(db)
        createM3uEpisodeTable(db)
        createMatchTable(db)
        createLanguageTable(db)
        db.execSQL(
            """CREATE TABLE categories (
                pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL,
                position INTEGER NOT NULL, PRIMARY KEY (pl, kind, id))"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 2 only adds the poster cache; the imported catalogs are kept.
        if (oldVersion < 2) createPosterTable(db)
        // Version 3: titles are cleaned and matched by IMDb id now, so forget the old
        // "no poster found" answers (the catalogs themselves are kept).
        if (oldVersion < 3) db.execSQL("DELETE FROM posters")
        // Version 4: each provider's own title tags ("4K-D+ - ", "4k-NF - ") are learned and
        // removed, so look posters up again with the cleaner titles.
        if (oldVersion < 4) {
            createPrefixTable(db)
            db.execSQL("DELETE FROM posters")
        }
        // Version 5: genres (filled in by the next import).
        if (oldVersion < 5) runCatching { db.execSQL("ALTER TABLE items ADD COLUMN genre TEXT") }
        // Version 6: the matched title's proper name; titles like "007 - A View to a Kill" are
        // looked up again with the improved matching.
        if (oldVersion < 6) {
            runCatching { db.execSQL("ALTER TABLE posters ADD COLUMN title TEXT") }
            db.execSQL("DELETE FROM posters WHERE poster = ''")
        }
        // Version 7: release years taken from a number in the title by mistake ("2038 Origin
        // Unknown" came out as a 2038 release, "1917" as 1917) are worked out again.
        if (oldVersion < 7) runCatching { fixYearsFromNames(db) }
        // Version 8: titles are only matched to a same-named title from (about) the same year,
        // so look posters up again (some showed another film's poster and details).
        if (oldVersion < 8) db.execSQL("DELETE FROM posters")
        // Version 9: each title's fingerprint (imports only write what changed), titles you've
        // fixed by hand ("Fix poster"), and posters looked up again: matched by the provider's
        // TMDB id where it has one, and with cleaner titles.
        if (oldVersion < 9) {
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN h INTEGER") }
            createPosterFixTable(db)
            db.execSQL("DELETE FROM posters")
        }
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE items ADD COLUMN stalker_ref TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN stalker_variant TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN provider_plot TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN provider_duration INTEGER")
        }
        // Version 11: episodes of series read from an M3U playlist's own entries (a new table;
        // everything already imported is kept).
        if (oldVersion < 11) createM3uEpisodeTable(db)
        // Version 12: each title's match in your addons saved in full (so rows come back with
        // their backdrops, logos and details straight away), each title's original language,
        // and a mark on titles known to be in another language. New tables and one new column:
        // everything already imported and every saved poster is kept.
        if (oldVersion < 12) {
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN fl INTEGER") }
            // Titles are cleaned better now ("Elf 4K [4K]", "Barbie (Kor Sub)") and looked up on
            // TMDB when your addons don't have them: forget the old "no poster found" answers.
            runCatching { db.execSQL("DELETE FROM posters WHERE poster = ''") }
            createMatchTable(db)
            createLanguageTable(db)
        }
        // Version 13: Tidy View's genres (tg) and this week's trending order (tr) on each title,
        // and the genre file they're read from. Worked out again in the background: nothing lost.
        if (oldVersion < 13) {
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN tg INTEGER") }
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN tr INTEGER") }
            createTidyGenreTable(db)
        }
        // Version 14: adult titles marked (ad = 1) so Tidy View keeps them in its Adult folder only.
        // Existing titles are marked by [tagAdultTitles] before Tidy View is next shown.
        if (oldVersion < 14) runCatching { db.execSQL("ALTER TABLE items ADD COLUMN ad INTEGER") }
    }

    private fun createTidyGenreTable(db: SQLiteDatabase) {
        // nuvio-data's genre file: k = kind key, tmdb = TMDB id, norm = [normalize]d title (one row
        // per title, a second for its original title), bits = [TidyGenres] bits.
        db.execSQL("CREATE TABLE IF NOT EXISTS tidy_genres (k TEXT NOT NULL, tmdb TEXT NOT NULL, norm TEXT, year INTEGER, bits INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_tmdb ON tidy_genres(k, tmdb)")
        db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_norm ON tidy_genres(k, norm)")
    }

    private fun createMatchTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS matches (uid TEXT PRIMARY KEY, meta TEXT NOT NULL, detailed INTEGER NOT NULL DEFAULT 0)")
    }

    private fun createLanguageTable(db: SQLiteDatabase) {
        // k: the title's key ([languageKey]); lang: its original language ("en", "fr"…), or "" when
        // TMDB didn't know it (asked again after a month).
        db.execSQL("CREATE TABLE IF NOT EXISTS langs (k TEXT PRIMARY KEY, lang TEXT NOT NULL, checked INTEGER NOT NULL)")
    }

    // ------------------------------------------------------------------ saved addon matches

    /** Saved matches (see [VodMatchJson]) for these titles, by uid, with whether they're complete. */
    fun savedMatches(uids: Collection<String>): Map<String, Pair<String, Boolean>> {
        if (uids.isEmpty()) return emptyMap()
        val out = HashMap<String, Pair<String, Boolean>>()
        uids.distinct().chunked(400).forEach { part ->
            readableDatabase.rawQuery(
                "SELECT uid, meta, detailed FROM matches WHERE uid IN (${part.joinToString(",") { "?" }})",
                part.toTypedArray()
            ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getString(1) to (c.getInt(2) != 0) }
        }
        return out
    }

    fun saveMatch(uid: String, meta: String, detailed: Boolean) {
        writableDatabase.insertWithOnConflict("matches", null, ContentValues().apply {
            put("uid", uid); put("meta", meta); put("detailed", if (detailed) 1 else 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ------------------------------------------------------------------ original languages

    /**
     * Titles not checked yet (or not found a month ago), one per title: titles set aside only on a
     * guess (a language group or label) first, so an English one among them comes back quickly,
     * then the newest.
     */
    fun needingLanguage(limit: Int, retryBefore: Long): List<VodItem> =
        query(
            "SELECT * FROM items WHERE (fl IS NULL OR fl = $FL_GUESS) AND NOT EXISTS (SELECT 1 FROM langs l WHERE l.k = items.kind || $DUP_KEY AND (l.lang != '' OR l.checked > ?)) " +
                "GROUP BY items.kind || $DUP_KEY ORDER BY MAX(IFNULL(fl, 0)) DESC, MAX(added) DESC LIMIT $limit",
            arrayListOf(retryBefore.toString())
        )

    /** Which of these keys already have an answer (any language; "" counts only if recent). */
    fun knownLanguages(keys: Collection<String>, retryBefore: Long): Set<String> {
        if (keys.isEmpty()) return emptySet()
        val out = HashSet<String>()
        keys.distinct().chunked(400).forEach { part ->
            readableDatabase.rawQuery(
                "SELECT k FROM langs WHERE (lang != '' OR checked > ?) AND k IN (${part.joinToString(",") { "?" }})",
                (listOf(retryBefore.toString()) + part).toTypedArray()
            ).use { c -> while (c.moveToNext()) out += c.getString(0) }
        }
        return out
    }

    /**
     * Saves original languages ([languageKey] to "en", "fr"…, or "" for unknown) and marks every
     * copy of a title in another language, so lists leave it out from now on; an English title
     * set aside on a guess (its group or label) is put back. Returns how many titles changed.
     */
    fun saveLanguages(found: Map<String, String>): Int {
        if (found.isEmpty()) return 0
        val db = writableDatabase
        val now = System.currentTimeMillis()
        var marked = 0
        browseTransaction(db, " AND fl IS NULL") {
            val put = db.compileStatement("INSERT OR REPLACE INTO langs (k, lang, checked) VALUES (?,?,?)")
            // Another language: marked for sure (a guess becomes certain). English: a guess is undone.
            val markTmdb = db.compileStatement("UPDATE items SET fl = $FL_SURE WHERE (fl IS NULL OR fl = $FL_GUESS) AND kind = ? AND tmdb = ?")
            val markName = db.compileStatement("UPDATE items SET fl = $FL_SURE WHERE (fl IS NULL OR fl = $FL_GUESS) AND kind = ? AND norm = ? AND items.kind || $DUP_KEY = ?")
            val backTmdb = db.compileStatement("UPDATE items SET fl = NULL WHERE fl = $FL_GUESS AND kind = ? AND tmdb = ?")
            val backName = db.compileStatement("UPDATE items SET fl = NULL WHERE fl = $FL_GUESS AND kind = ? AND norm = ? AND items.kind || $DUP_KEY = ?")
            for ((k, lang) in found) {
                put.clearBindings(); put.bindString(1, k); put.bindString(2, lang); put.bindLong(3, now); put.executeInsert()
                val foreign = isForeignLanguage(lang)
                if (!foreign && !lang.equals("en", ignoreCase = true)) continue
                val kind = if (k.startsWith(VodKind.SERIES.key)) VodKind.SERIES.key else VodKind.MOVIE.key
                val rest = k.removePrefix(kind)
                if (rest.startsWith("t")) {
                    val stmt = if (foreign) markTmdb else backTmdb
                    stmt.clearBindings(); stmt.bindString(1, kind); stmt.bindString(2, rest.substring(1))
                    marked += stmt.executeUpdateDelete()
                } else if (rest.startsWith("n")) {
                    val norm = rest.substring(1).substringBeforeLast('|')
                    val stmt = if (foreign) markName else backName
                    stmt.clearBindings(); stmt.bindString(1, kind); stmt.bindString(2, norm); stmt.bindString(3, k)
                    marked += stmt.executeUpdateDelete()
                }
            }
        }
        return marked
    }

    /**
     * Marks one provider's titles that are in another language: from saved languages, from its
     * group names ("FR | Films", "Bollywood") and from its own title labels ("DE - …"). Run after
     * every import (an import writes changed titles afresh, without their mark).
     */
    fun markForeign(playlistId: String) {
        val db = writableDatabase
        browseTransaction(db, " AND fl IS NULL") {
            db.execSQL(
                "UPDATE items SET fl = $FL_SURE WHERE pl = ? AND (fl IS NULL OR fl = $FL_GUESS) AND items.kind || $DUP_KEY IN (SELECT k FROM langs WHERE lang != '' AND lang != 'en')",
                arrayOf(playlistId)
            )
            val foreignGroups = ArrayList<Pair<String, String>>()
            db.rawQuery("SELECT kind, id, name FROM categories WHERE pl = ?", arrayOf(playlistId)).use { c ->
                while (c.moveToNext()) if (VodLanguageTags.groupIsForeign(c.getString(2))) foreignGroups += c.getString(0) to c.getString(1)
            }
            foreignGroups.forEach { (kind, cat) ->
                // Only a guess: a group can hold the odd English title (an Australian film in "Netflix Asia").
                db.execSQL("UPDATE items SET fl = $FL_GUESS WHERE pl = ? AND kind = ? AND cat = ? AND fl IS NULL", arrayOf(playlistId, kind, cat))
            }
            run {
                val rows = ArrayList<Pair<Long, Int>>()
                db.rawQuery("SELECT rowid, name, fl FROM items WHERE pl = ? AND (fl IS NULL OR fl = $FL_GUESS)", arrayOf(playlistId)).use { c ->
                    while (c.moveToNext()) {
                        val signal = VodLanguageTags.titleSignal(c.getString(1))
                        val current = if (c.isNull(2)) 0 else c.getInt(2)
                        if (signal == VodLanguageTags.SURE || (signal == VodLanguageTags.GUESS && current == 0)) rows += c.getLong(0) to signal
                    }
                }
                if (rows.isNotEmpty()) {
                    val stmt = db.compileStatement("UPDATE items SET fl = ? WHERE rowid = ?")
                    rows.forEach { (id, fl) -> stmt.clearBindings(); stmt.bindLong(1, fl.toLong()); stmt.bindLong(2, id); stmt.executeUpdateDelete() }
                }
            }
            // Guesses TMDB has already said are English stay on the lists.
            db.execSQL(
                "UPDATE items SET fl = NULL WHERE pl = ? AND fl = $FL_GUESS AND items.kind || $DUP_KEY IN (SELECT k FROM langs WHERE lang = 'en')",
                arrayOf(playlistId)
            )
        }
    }

    /** Every provider's titles, as [markForeign] (when the setting is switched on). */
    fun markForeignAll() {
        val ids = ArrayList<String>()
        readableDatabase.rawQuery("SELECT DISTINCT pl FROM categories", null).use { c -> while (c.moveToNext()) ids += c.getString(0) }
        ids.forEach { runCatching { markForeign(it) } }
    }

    private fun fixYearsFromNames(db: SQLiteDatabase) {
        val firstAny = Regex("(19|20)\\d{2}")
        val fixes = ArrayList<Pair<Long, Int?>>()
        db.rawQuery("SELECT rowid, name, year FROM items WHERE year IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val year = c.getInt(2)
                val fromNameBefore = setOfNotNull(
                    firstAny.find(name)?.value?.toIntOrNull(),
                    yearInTitle(name)
                )
                val proper = releaseYearInName(name)
                // Only years that came from the title: a year the provider sent is left alone.
                if (year in fromNameBefore && proper != year) fixes += c.getLong(0) to proper
                else if (year > latestYear()) fixes += c.getLong(0) to proper
            }
        }
        if (fixes.isEmpty()) return
        browseTransaction(db) {
            val stmt = db.compileStatement("UPDATE items SET year = ? WHERE rowid = ?")
            fixes.forEach { (rowid, y) ->
                stmt.clearBindings()
                if (y == null) stmt.bindNull(1) else stmt.bindLong(1, y.toLong())
                stmt.bindLong(2, rowid)
                stmt.executeUpdateDelete()
            }
        }
    }

    /**
     * Titles with no release year, given the year in their name ("Movie (2019)", "Movie 2019").
     * Many providers send an empty year field, and the year in the name was never tried after
     * an empty one, so Newest and Oldest Release had nothing to sort by. Returns how many.
     */
    /** Gives back space left empty by removed titles (see SqliteCompact). */
    fun compact(): Long = mutateBrowseCache {
        // VACUUM can renumber rowids: this table's primary key is text, not INTEGER.
        com.nuvio.tv.livetv.data.SqliteCompact.compactIfWasteful(writableDatabase, "On Demand")
    }

    /**
     * Release years for titles imported before years were read from their names (imports read
     * them now). A one-time fix: it used to run on every start, scanning every title without a
     * year (often tens of thousands) and finding nothing new. Done once, then remembered.
     */
    private val yearsFilledMark get() = java.io.File(appContext.noBackupFilesDir, "ondemand_years_filled")

    fun fillMissingYears(): Int {
        if (yearsFilledMark.exists()) return 0
        val n = fillMissingYearsOnce()
        runCatching { yearsFilledMark.createNewFile() }
        return n
    }

    private fun fillMissingYearsOnce(): Int {
        val db = writableDatabase
        val found = ArrayList<Pair<Long, Int>>()
        db.rawQuery("SELECT rowid, name FROM items WHERE year IS NULL", null).use { c ->
            while (c.moveToNext()) {
                val y = releaseYearInName(c.getString(1) ?: continue) ?: continue
                found += c.getLong(0) to y
            }
        }
        if (found.isEmpty()) return 0
        browseTransaction(db) {
            val stmt = db.compileStatement("UPDATE items SET year = ? WHERE rowid = ?")
            found.forEach { (rowid, y) ->
                stmt.clearBindings(); stmt.bindLong(1, y.toLong()); stmt.bindLong(2, rowid); stmt.executeUpdateDelete()
            }
        }
        return found.size
    }

    private fun createPrefixTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS prefixes (pl TEXT NOT NULL, prefix TEXT NOT NULL, PRIMARY KEY (pl, prefix))")
    }

    // ------------------------------------------------------------------ provider title tags

    /**
     * Works out a provider's own title tags from its catalog: a short bit before " - ", " | "
     * or ": " that starts many titles ("4K-D+ - Toy Story 5", "4k-NF - Roommates", "EN - …")
     * is a tag, not part of the name. Every provider labels things its own way, so this is
     * learned rather than listed.
     */
    fun learnPrefixes(playlistId: String) {
        val counts = HashMap<String, Int>()
        var total = 0
        readableDatabase.rawQuery("SELECT name FROM items WHERE pl = ?", arrayOf(playlistId)).use { c ->
            while (c.moveToNext()) {
                total++
                leadingSegment(c.getString(0))?.let { counts[it] = (counts[it] ?: 0) + 1 }
            }
        }
        val threshold = maxOf(15, total / 500)
        val learned = counts.filter { (seg, n) -> n >= threshold && seg.split(' ').size <= 4 }.keys
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("prefixes", "pl = ?", arrayOf(playlistId))
            learned.forEach { p ->
                db.insertWithOnConflict("prefixes", null, ContentValues().apply { put("pl", playlistId); put("prefix", p) },
                    SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        loadPrefixes()
    }

    fun hasLearnedPrefixes(playlistId: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM prefixes WHERE pl = ? LIMIT 1", arrayOf(playlistId)).use { it.moveToFirst() }

    /** Loads every provider's learned tags into memory (used by [displayTitle]). */
    fun loadPrefixes() {
        val set = HashSet<String>()
        runCatching {
            readableDatabase.rawQuery("SELECT prefix FROM prefixes", null).use { c -> while (c.moveToNext()) set += c.getString(0) }
        }
        knownPrefixes = set
    }

    private fun createPosterFixTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS poster_fix (uid TEXT PRIMARY KEY, title TEXT NOT NULL, year INTEGER)")
    }

    /** The name (and year) you typed for a title with "Fix poster", if any. */
    fun posterFix(uid: String): Pair<String, Int?>? =
        readableDatabase.rawQuery("SELECT title, year FROM poster_fix WHERE uid = ?", arrayOf(uid)).use { c ->
            if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) null else c.getInt(1)) else null
        }

    /** Sets (or with a blank [title], clears) a title's "Fix poster" name, and forgets its old poster. */
    fun setPosterFix(uid: String, title: String, year: Int?) {
        val db = writableDatabase
        if (title.isBlank()) db.delete("poster_fix", "uid = ?", arrayOf(uid))
        else db.insertWithOnConflict("poster_fix", null, ContentValues().apply {
            put("uid", uid); put("title", title.trim()); if (year != null) put("year", year) else putNull("year")
        }, SQLiteDatabase.CONFLICT_REPLACE)
        db.delete("posters", "uid = ?", arrayOf(uid))
        db.delete("matches", "uid = ?", arrayOf(uid))
    }

    private fun createPosterTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS posters (uid TEXT PRIMARY KEY, poster TEXT, checked INTEGER NOT NULL, title TEXT)")
    }

    // ------------------------------------------------------------------ poster cache

    /**
     * Posters found in your addons, remembered between app starts so On Demand doesn't look
     * them up again every time. An empty value means "none of your addons had it" (retried
     * after a week).
     */
    fun cachedPoster(uid: String): Pair<String, Long>? =
        readableDatabase.rawQuery("SELECT poster, checked FROM posters WHERE uid = ?", arrayOf(uid)).use { c ->
            if (c.moveToFirst()) (c.getString(0) ?: "") to c.getLong(1) else null
        }

    fun cachePoster(uid: String, poster: String?, title: String? = null) {
        writableDatabase.insertWithOnConflict("posters", null, ContentValues().apply {
            put("uid", uid); put("poster", poster ?: ""); put("checked", System.currentTimeMillis())
            if (title != null) put("title", title)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun cachedPosters(uids: Collection<String>): Map<String, String> {
        val out = HashMap<String, String>()
        uids.distinct().chunked(400).forEach { part ->
            readableDatabase.rawQuery(
                "SELECT uid, poster FROM posters WHERE uid IN (${part.joinToString(",") { "?" }}) AND poster != ''",
                part.toTypedArray()
            ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getString(1) }
        }
        return out
    }

    /** The proper name from your addons' match ("A View to a Kill"), if one was found. */
    fun cachedTitle(uid: String): String? =
        readableDatabase.rawQuery("SELECT title FROM posters WHERE uid = ?", arrayOf(uid)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }

    /** Category names, for parental locks on "Watch On Demand" results. */
    fun categoryName(playlistId: String, kind: VodKind, id: String): String? =
        readableDatabase.rawQuery(
            "SELECT name FROM categories WHERE pl = ? AND kind = ? AND id = ?", arrayOf(playlistId, kind.key, id)
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** The saved categories (id to name), in their order. */
    fun categories(playlistId: String, kind: VodKind): List<Pair<String, String>> =
        readableDatabase.rawQuery(
            "SELECT id, name FROM categories WHERE pl = ? AND kind = ? ORDER BY position", arrayOf(playlistId, kind.key)
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }

    // ------------------------------------------------------------------ writing

    /** What the last [replace] actually changed: titles written, and titles removed. */
    @Volatile var lastChanges: Pair<Int, Int> = 0 to 0
        private set

    /** A title's details as one number: the same number means nothing to write. */
    private fun fingerprint(it: VodItem): Long {
        var h = 1125899906842597L
        for (s in arrayOf(it.name, it.icon, it.categoryId, it.ext, it.tmdbId, it.year?.toString(), it.rating, it.addedSec.toString(), it.genre)) {
            h = 31 * h + (s?.hashCode() ?: 7)
        }
        // Keep existing Xtream fingerprints stable: the new optional fields do not rewrite old catalogues.
        if (it.stalkerRef != null) for (s in arrayOf(it.stalkerRef.encode(), it.stalkerSeriesVariant, it.providerPlot, it.providerDurationSeconds?.toString())) {
            h = 31 * h + (s?.hashCode() ?: 7)
        }
        return if (h == 0L) 1L else h
    }

    private class ImportedItem(var fingerprint: Long, var seen: Boolean = false)

    /**
     * Brings one provider's catalog of [kind] up to date in a single transaction. Only titles that
     * are new or changed are written, and titles the provider no longer lists are removed: every
     * import used to delete and write back the whole catalog (100,000+ titles), even when only a
     * few had changed. The first import of a catalog writes with the search indexes off and builds
     * them once at the end, which is much quicker than keeping them up to date title by title.
     */
    fun replace(
        playlistId: String,
        kind: VodKind,
        categories: List<Pair<String, String>>,
        items: Sequence<VodItem>,
        /** Asked after the last item: false when the list wasn't the whole catalog, so nothing is removed. */
        complete: () -> Boolean = { true }
    ): Int {
        val db = writableDatabase
        val existing = HashMap<String, ImportedItem>()
        db.rawQuery("SELECT id, h FROM items WHERE pl = ? AND kind = ?", arrayOf(playlistId, kind.key)).use { c ->
            while (c.moveToNext()) existing[c.getString(0)] = ImportedItem(if (c.isNull(1)) 0L else c.getLong(1))
        }
        val bulk = existing.isEmpty()
        var unseen = existing.size
        var count = 0
        var written = 0
        var removed = 0
        browseTransaction(db) {
            if (bulk) {
                db.execSQL("DROP INDEX IF EXISTS items_cat")
                db.execSQL("DROP INDEX IF EXISTS items_norm")
                db.execSQL("DROP INDEX IF EXISTS items_tmdb")
                db.execSQL("DROP INDEX IF EXISTS items_added")
            }
            db.delete("categories", "pl = ? AND kind = ?", arrayOf(playlistId, kind.key))
            categories.forEachIndexed { i, (id, name) ->
                db.insertWithOnConflict("categories", null, ContentValues().apply {
                    put("pl", playlistId); put("kind", kind.key); put("id", id); put("name", name); put("position", i)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            val adultCats = categories.filter { (_, name) -> com.nuvio.tv.livetv.parental.ParentalControls.isAdult(name) }.mapTo(HashSet()) { it.first }
            val stmt = db.compileStatement(
                "INSERT OR REPLACE INTO items (pl, kind, id, name, norm, icon, cat, ext, tmdb, year, rating, added, genre, h, stalker_ref, stalker_variant, provider_plot, provider_duration, ad) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
            )
            items.forEach { it ->
                count++
                val previous = existing[it.id]
                if (previous != null && !previous.seen) {
                    previous.seen = true
                    unseen--
                }
                val h = fingerprint(it)
                if (previous?.fingerprint == h) return@forEach // unchanged
                stmt.clearBindings()
                stmt.bindString(1, playlistId)
                stmt.bindString(2, kind.key)
                stmt.bindString(3, it.id)
                stmt.bindString(4, it.name)
                stmt.bindString(5, normalize(it.name))
                it.icon?.let { v -> stmt.bindString(6, v) } ?: stmt.bindNull(6)
                stmt.bindString(7, it.categoryId)
                it.ext?.let { v -> stmt.bindString(8, v) } ?: stmt.bindNull(8)
                it.tmdbId?.let { v -> stmt.bindString(9, v) } ?: stmt.bindNull(9)
                it.year?.let { v -> stmt.bindLong(10, v.toLong()) } ?: stmt.bindNull(10)
                it.rating?.let { v -> stmt.bindString(11, v) } ?: stmt.bindNull(11)
                stmt.bindLong(12, it.addedSec)
                it.genre?.let { v -> stmt.bindString(13, v) } ?: stmt.bindNull(13)
                stmt.bindLong(14, h)
                it.stalkerRef?.encode()?.let { v -> stmt.bindString(15, v) } ?: stmt.bindNull(15)
                it.stalkerSeriesVariant?.let { v -> stmt.bindString(16, v) } ?: stmt.bindNull(16)
                it.providerPlot?.let { v -> stmt.bindString(17, v) } ?: stmt.bindNull(17)
                it.providerDurationSeconds?.let { v -> stmt.bindLong(18, v) } ?: stmt.bindNull(18)
                // 2 = looks adult (its name or its group), checked properly by [tagAdultTitles]; null = not checked yet.
                if (it.categoryId in adultCats || com.nuvio.tv.livetv.parental.ParentalControls.isAdultTitle(it.name, it.genre)) stmt.bindLong(19, 2L) else stmt.bindNull(19)
                stmt.executeInsert()
                if (previous == null) existing[it.id] = ImportedItem(h, seen = true)
                else previous.fingerprint = h // identical duplicates are written once; changed ones keep the last value
                written++
            }
            // Titles the provider no longer lists.
            if (unseen > 0 && complete()) {
                db.compileStatement("DELETE FROM items WHERE pl = ? AND kind = ? AND id = ?").use { del ->
                    existing.forEach { (id, state) ->
                        if (!state.seen) {
                            del.clearBindings(); del.bindString(1, playlistId); del.bindString(2, kind.key); del.bindString(3, id)
                            removed += del.executeUpdateDelete()
                        }
                    }
                }
            }
            if (bulk) {
                db.execSQL("CREATE INDEX IF NOT EXISTS items_cat ON items(kind, pl, cat)")
                db.execSQL("CREATE INDEX IF NOT EXISTS items_norm ON items(kind, norm)")
                db.execSQL("CREATE INDEX IF NOT EXISTS items_tmdb ON items(kind, tmdb)")
                db.execSQL("CREATE INDEX IF NOT EXISTS items_added ON items(kind, added)")
            }
        }
        lastChanges = written to removed
        return count
    }

    /** Drops every provider not in [keepPlaylistIds]; returns the ones it dropped. */
    fun removeExcept(keepPlaylistIds: Set<String>): Set<String> {
        val db = writableDatabase
        val existing = HashSet<String>()
        db.rawQuery("SELECT DISTINCT pl FROM items UNION SELECT DISTINCT pl FROM categories", null).use { c ->
            while (c.moveToNext()) existing += c.getString(0)
        }
        db.rawQuery("SELECT DISTINCT pl FROM m3u_episodes", null).use { c ->
            while (c.moveToNext()) existing += c.getString(0)
        }
        val dropped = existing - keepPlaylistIds
        if (dropped.isNotEmpty()) mutateBrowseCache {
            dropped.forEach { pl ->
                db.delete("items", "pl = ?", arrayOf(pl))
                db.delete("categories", "pl = ?", arrayOf(pl))
                db.delete("m3u_episodes", "pl = ?", arrayOf(pl))
            }
        }
        return dropped
    }

    // ------------------------------------------------------------------ reading

    /** Titles still waiting for genres that have a TMDB id, newest first. */
    fun needingGenres(limit: Int): List<VodItem> =
        query("SELECT * FROM items WHERE genre IS NULL AND tmdb IS NOT NULL ORDER BY added DESC LIMIT $limit", arrayListOf())

    fun countNeedingGenres(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE genre IS NULL AND tmdb IS NOT NULL", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    /** Marks a title as looked up even when no genres were found (so it isn't retried). */
    fun setGenre(item: VodItem, genres: String) = mutateBrowseCache(" AND genre LIKE ?") {
        writableDatabase.execSQL(
            "UPDATE items SET genre = ? WHERE pl = ? AND kind = ? AND id = ? AND genre IS NULL",
            arrayOf(genres, item.playlistId, item.kind.key, item.id)
        )
    }

    /** Fills in genres from your addons' match, when the provider didn't send any. */
    fun fillGenre(item: VodItem, genres: String) = mutateBrowseCache(" AND genre LIKE ?") {
        writableDatabase.execSQL(
            "UPDATE items SET genre = ? WHERE pl = ? AND kind = ? AND id = ? AND (genre IS NULL OR genre = '')",
            arrayOf(genres, item.playlistId, item.kind.key, item.id)
        )
    }

    /** Genres across a kind's catalog, most common first ("Action" 1,204…). */
    fun genres(kind: VodKind): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        val display = HashMap<String, String>()
        readableDatabase.rawQuery("SELECT genre FROM items WHERE kind = ? AND genre IS NOT NULL AND genre != ''", arrayOf(kind.key)).use { c ->
            while (c.moveToNext()) {
                c.getString(0).split(',', '/', '|', '&', ';').map { it.trim() }.filter { it.length in 2..30 }.distinct().forEach { g ->
                    val k = g.lowercase()
                    counts[k] = (counts[k] ?: 0) + 1
                    display.putIfAbsent(k, g.replaceFirstChar { ch -> ch.uppercase() })
                }
            }
        }
        return counts.entries.filter { it.value >= 3 }.sortedByDescending { it.value }.map { display[it.key]!! to it.value }
    }

    // ------------------------------------------------------------------ Tidy View's genres

    /** One title from the genre file: TMDB id, year, [TidyGenres] bits, title and original title. */
    class GenreFileRow(val kind: VodKind, val tmdb: String, val year: Int?, val bits: Int, val title: String, val original: String?)

    /** Replaces the saved genre file with [rows] (read as they're written). */
    fun replaceGenreFile(rows: Sequence<GenreFileRow>): Int {
        val db = writableDatabase
        var n = 0
        db.beginTransaction()
        try {
            db.execSQL("DROP INDEX IF EXISTS tidy_genres_tmdb")
            db.execSQL("DROP INDEX IF EXISTS tidy_genres_norm")
            db.delete("tidy_genres", null, null)
            val stmt = db.compileStatement("INSERT INTO tidy_genres (k, tmdb, norm, year, bits) VALUES (?,?,?,?,?)")
            fun add(r: GenreFileRow, title: String) {
                val norm = normalize(title)
                stmt.clearBindings()
                stmt.bindString(1, r.kind.key)
                stmt.bindString(2, r.tmdb)
                if (norm.isEmpty()) stmt.bindNull(3) else stmt.bindString(3, norm)
                r.year?.let { stmt.bindLong(4, it.toLong()) } ?: stmt.bindNull(4)
                stmt.bindLong(5, r.bits.toLong())
                stmt.executeInsert()
            }
            rows.forEach { r ->
                add(r, r.title)
                r.original?.takeIf { it.isNotBlank() && !it.equals(r.title, ignoreCase = true) }?.let { add(r, it) }
                n++
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_tmdb ON tidy_genres(k, tmdb)")
            db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_norm ON tidy_genres(k, norm)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return n
    }

    fun hasGenreFile(): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM tidy_genres LIMIT 1", null).use { it.moveToFirst() }

    /** Titles whose Tidy View genres aren't worked out yet (or only guessed, when [orGuessed]). */
    fun needsTidyGenres(orGuessed: Boolean): Boolean {
        val guessed = if (orGuessed) " OR (tg & ${TidyGenres.GUESS}) != 0" else ""
        val open = readableDatabase.rawQuery("SELECT 1 FROM items WHERE tg IS NULL$guessed LIMIT 1", null).use { it.moveToFirst() }
        return open || hasMatchGenresToUse()
    }

    private val matchJoin = "matches m ON m.uid = items.kind || ':' || items.pl || ':' || items.id"

    /** Guessed titles whose poster match (from your addons or TMDB) has saved genres to take instead. */
    private fun hasMatchGenresToUse(): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM items JOIN $matchJoin WHERE (items.tg & ${TidyGenres.GUESS}) != 0 AND m.meta LIKE '%\"g\":[%' LIMIT 1", null
        ).use { it.moveToFirst() }

    /**
     * Works out Tidy View's genres for every title that doesn't have them yet: from the genre
     * file by TMDB id, else by the same name within a year; titles the file doesn't have (or with
     * no file yet) from the provider's genre text and the name of their group, marked as guessed
     * so a genre file can replace them. A few seconds even for a big catalog. Returns titles done.
     */
    fun tagTidyGenres(): Int = mutateBrowseCache {
        val db = writableDatabase
        var done = 0
        val open = "(tg IS NULL OR (tg & ${TidyGenres.GUESS}) != 0)"
        val hasFile = hasGenreFile()
        db.beginTransaction()
        try {
            if (hasFile) {
                done += db.compileStatement(
                    """UPDATE items SET tg = (SELECT g.bits FROM tidy_genres g WHERE g.k = items.kind AND g.tmdb = items.tmdb LIMIT 1)
                       WHERE $open AND tmdb IS NOT NULL AND tmdb != ''
                       AND EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind AND g.tmdb = items.tmdb)"""
                ).use { it.executeUpdateDelete() }
                val sameName = """g.k = items.kind AND g.norm = items.norm
                       AND (items.year IS NULL OR g.year IS NULL OR g.year BETWEEN items.year - 1 AND items.year + 1)"""
                done += db.compileStatement(
                    """UPDATE items SET tg = (SELECT g.bits FROM tidy_genres g WHERE $sameName ORDER BY g.year IS NULL LIMIT 1)
                       WHERE $open AND norm != '' AND EXISTS (SELECT 1 FROM tidy_genres g WHERE $sameName)"""
                ).use { it.executeUpdateDelete() }
            }
            // Titles already matched for their poster (your addons or TMDB) carry real genres.
            val fromMatch = ArrayList<Pair<Long, Int>>()
            db.rawQuery(
                "SELECT items.rowid, m.meta FROM items JOIN $matchJoin WHERE (items.tg IS NULL OR (items.tg & ${TidyGenres.GUESS}) != 0) AND m.meta LIKE '%\"g\":[%'", null
            ).use { c ->
                while (c.moveToNext()) {
                    val genres = runCatching { org.json.JSONObject(c.getString(1)).optJSONArray("g") }.getOrNull() ?: continue
                    val bits = TidyGenres.fromText((0 until genres.length()).joinToString(", ") { genres.optString(it) })
                    if (bits != 0) fromMatch += c.getLong(0) to bits
                }
            }
            if (fromMatch.isNotEmpty()) {
                val set = db.compileStatement("UPDATE items SET tg = ? WHERE rowid = ?")
                for ((row, bits) in fromMatch) {
                    set.clearBindings(); set.bindLong(1, bits.toLong()); set.bindLong(2, row)
                    done += set.executeUpdateDelete()
                }
                set.close()
            }
            // The rest: the provider's genre text and the group's name, once per group and text.
            val groups = HashMap<String, String>()
            db.rawQuery("SELECT pl, kind, id, name FROM categories", null).use { c ->
                while (c.moveToNext()) groups["${c.getString(0)}|${c.getString(1)}|${c.getString(2)}"] = c.getString(3)
            }
            val update = db.compileStatement(
                "UPDATE items SET tg = ? WHERE tg IS NULL AND pl = ? AND kind = ? AND cat = ? AND IFNULL(genre, '') = ?"
            )
            // Read first, then written (a list being read mustn't change under it).
            val todo = ArrayList<Array<String>>()
            db.rawQuery("SELECT DISTINCT pl, kind, cat, IFNULL(genre, '') FROM items WHERE tg IS NULL", null).use { c ->
                while (c.moveToNext()) todo += arrayOf(c.getString(0), c.getString(1), c.getString(2), c.getString(3))
            }
            val fromGroup = HashMap<String, Int>()
            for ((pl, kind, cat, genre) in todo) {
                var bits = TidyGenres.fromText(genre)
                if (bits == 0) bits = fromGroup.getOrPut("$pl|$kind|$cat") { TidyGenres.fromText(groups["$pl|$kind|$cat"]) }
                update.clearBindings()
                update.bindLong(1, (bits or TidyGenres.GUESS).toLong())
                update.bindString(2, pl); update.bindString(3, kind); update.bindString(4, cat); update.bindString(5, genre)
                done += update.executeUpdateDelete()
            }
            update.close()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        done
    }

    /**
     * How many titles of [kind] are in each of [TidyGenres.ALL] (by bit), and in none ([TidyGenres.ALL].size):
     * with the same playlist, hidden groups and language as the folders' own lists.
     */
    fun tidyGenreCounts(kind: VodKind, excludeCategories: Set<String>, playlist: String?, hideForeign: Boolean): IntArray {
        val out = IntArray(TidyGenres.ALL.size + 1)
        val where = StringBuilder("kind = ?")
        val args = arrayListOf(kind.key)
        if (hideForeign) where.append(" AND fl IS NULL")
        if (playlist != null) { where.append(" AND pl = ?"); args += playlist }
        excludeCategories.sorted().forEach { uid ->
            val parts = uid.split(':', limit = 3)
            if (parts.size == 3 && parts[0] == kind.key) {
                where.append(" AND NOT (pl = ? AND cat = ?)")
                args += parts[1]; args += parts[2]
            }
        }
        where.append(" AND IFNULL(ad, 0) = 0")
        readableDatabase.rawQuery("SELECT IFNULL(tg, 0), COUNT(*) FROM items WHERE $where GROUP BY tg", args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val tg = c.getInt(0); val n = c.getInt(1)
                if (tg and TidyGenres.ANY == 0) out[TidyGenres.ALL.size] += n
                else TidyGenres.ALL.forEach { g -> if (tg and g.mask != 0) out[g.bit] += n }
            }
        }
        return out
    }

    /**
     * Marks this week's trending titles of [kind] with their place (1st, 2nd…), for genre rows that
     * start with what's trending: every copy, by TMDB id, else the same name within a year.
     */
    fun setTrendRanks(kind: VodKind, picks: List<TitlePick>) = mutateBrowseCache {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE items SET tr = NULL WHERE kind = ? AND tr IS NOT NULL", arrayOf(kind.key))
            val byTmdb = db.compileStatement("UPDATE items SET tr = ? WHERE kind = ? AND tmdb = ? AND tr IS NULL")
            val byName = db.compileStatement(
                "UPDATE items SET tr = ? WHERE kind = ? AND norm = ? AND tr IS NULL AND (tmdb IS NULL OR tmdb = '') AND (year IS NULL OR year BETWEEN ? AND ?)"
            )
            picks.forEachIndexed { i, p ->
                p.tmdbId?.takeIf { it.isNotBlank() }?.let { id ->
                    byTmdb.clearBindings(); byTmdb.bindLong(1, i.toLong()); byTmdb.bindString(2, kind.key); byTmdb.bindString(3, id)
                    byTmdb.executeUpdateDelete()
                }
                val norm = normalize(p.title)
                if (norm.isNotEmpty()) {
                    val y = p.year
                    byName.clearBindings(); byName.bindLong(1, i.toLong()); byName.bindString(2, kind.key); byName.bindString(3, norm)
                    byName.bindLong(4, ((y ?: 0) - 1).toLong()); byName.bindLong(5, (if (y == null) 9999 else y + 1).toLong())
                    byName.executeUpdateDelete()
                }
            }
            byTmdb.close(); byName.close()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun createM3uEpisodeTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS m3u_episodes (
                pl TEXT NOT NULL, series TEXT NOT NULL, season INTEGER NOT NULL, episode INTEGER NOT NULL,
                title TEXT NOT NULL, url TEXT NOT NULL, image TEXT)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS m3u_episodes_series ON m3u_episodes(pl, series)")
    }

    /** Replaces one M3U playlist's episodes with [rows] (read as they're written). */
    fun replaceM3uEpisodes(playlistId: String, rows: Sequence<M3uEpisodeRow>): Int {
        val db = writableDatabase
        var n = 0
        db.beginTransaction()
        try {
            db.delete("m3u_episodes", "pl = ?", arrayOf(playlistId))
            val stmt = db.compileStatement("INSERT INTO m3u_episodes (pl, series, season, episode, title, url, image) VALUES (?,?,?,?,?,?,?)")
            rows.forEach { r ->
                stmt.clearBindings()
                stmt.bindString(1, playlistId)
                stmt.bindString(2, r.series)
                stmt.bindLong(3, r.season.toLong())
                stmt.bindLong(4, r.episode.toLong())
                stmt.bindString(5, r.title)
                stmt.bindString(6, r.url)
                r.image?.let { stmt.bindString(7, it) } ?: stmt.bindNull(7)
                stmt.executeInsert()
                n++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return n
    }

    fun clearM3uEpisodes(playlistId: String) {
        writableDatabase.delete("m3u_episodes", "pl = ?", arrayOf(playlistId))
    }

    /** A series' episodes from an M3U playlist, in order. */
    fun m3uEpisodes(playlistId: String, series: String): List<M3uEpisodeRow> {
        val out = ArrayList<M3uEpisodeRow>()
        readableDatabase.rawQuery(
            "SELECT season, episode, title, url, image FROM m3u_episodes WHERE pl = ? AND series = ? ORDER BY season, episode, rowid",
            arrayOf(playlistId, series)
        ).use { c ->
            while (c.moveToNext()) out += M3uEpisodeRow(series, c.getInt(0), c.getInt(1), c.getString(2), c.getString(3), if (c.isNull(4)) null else c.getString(4))
        }
        return out
    }

    /** How many titles of [kind] one provider has. */
    fun count(playlistId: String, kind: VodKind): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE pl = ? AND kind = ?", arrayOf(playlistId, kind.key)).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    fun hasAny(): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM items LIMIT 1", null).use { it.moveToFirst() }

    fun count(kind: VodKind): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE kind = ?", arrayOf(kind.key)).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    fun categories(kind: VodKind, hideForeign: Boolean = false): List<VodCategory> {
        val out = ArrayList<VodCategory>()
        val foreign = if (hideForeign) " AND i.fl IS NULL" else ""
        readableDatabase.rawQuery(
            """SELECT c.pl, c.id, c.name, (SELECT COUNT(*) FROM items i WHERE i.pl = c.pl AND i.kind = c.kind AND i.cat = c.id$foreign)
               FROM categories c WHERE c.kind = ? ORDER BY c.pl, c.position""",
            arrayOf(kind.key)
        ).use { c ->
            while (c.moveToNext()) {
                val n = c.getInt(3)
                if (n > 0) out += VodCategory(c.getString(0), kind, c.getString(1), c.getString(2), n)
            }
        }
        return out
    }

    /** A page of items: in one category, or across all (optionally newest first). */
    fun items(
        kind: VodKind,
        category: VodCategory?,
        excludeCategories: Set<String>,
        newestFirst: Boolean,
        limit: Int,
        offset: Int,
        sort: VodSort = VodSort.DEFAULT,
        genre: String? = null,
        merge: Boolean = true,
        seed: Long = 0,
        hideForeign: Boolean = false,
        signal: android.os.CancellationSignal? = null,
        /** Only this playlist's titles (null = every playlist). */
        playlist: String? = null,
        /** Tidy View's genre folders, Other and Trending-first order. */
        tidy: TidyFilter? = null
    ): List<VodItem> {
        val where = StringBuilder("kind = ?")
        val args = arrayListOf(kind.key)
        if (hideForeign) where.append(" AND fl IS NULL")
        if (playlist != null) {
            where.append(" AND pl = ?")
            args += playlist
        }
        if (tidy != null) {
            if (tidy.genreMask != 0) {
                where.append(" AND (tg & ?) != 0")
                args += tidy.genreMask.toString()
            }
            if (tidy.other) where.append(" AND (tg IS NULL OR (tg & ${TidyGenres.ANY}) = 0)")
            if (tidy.adult) {
                val picks = tidy.adultGroups.sorted().mapNotNull { uid -> uid.split(':', limit = 3).takeIf { it.size == 3 && it[0] == kind.key } }
                // Only titles marked adult: regular movies and shows in an adult group go in their genres instead.
                when {
                    tidy.adultTitles -> where.append(" AND ad != 0")
                    picks.isEmpty() -> where.append(" AND 0")
                    else -> {
                        where.append(picks.joinToString(" OR ", " AND ad != 0 AND (", ")") { "(pl = ? AND cat = ?)" })
                        picks.forEach { args += it[1]; args += it[2] }
                    }
                }
            } else where.append(" AND IFNULL(ad, 0) = 0")
        }
        if (genre != null) {
            where.append(" AND genre LIKE ?")
            args += "%$genre%"
        }
        if (category != null) {
            where.append(" AND pl = ? AND cat = ?")
            args += category.playlistId; args += category.id
        }
        excludeCategories.sorted().forEach { uid ->
            val parts = uid.split(':', limit = 3)
            if (parts.size == 3 && parts[0] == kind.key) {
                where.append(" AND NOT (pl = ? AND cat = ?)")
                args += parts[1]; args += parts[2]
            }
        }
        val group = if (merge) " GROUP BY $DUP_KEY" else ""
        val trendFirst = when {
            tidy?.trendFirst != true -> ""
            merge -> "(MIN(tr) IS NULL), MIN(tr), "
            else -> "(tr IS NULL), tr, "
        }
        val order = trendFirst + sort.orderBy(if (newestFirst) "added DESC" else "rowid", seed)
        val copies = if (merge) ", COUNT(*) AS copies" else ""
        // A fixed last tie-break: titles that sort the same (same year, same date added) must
        // come back in the same order on every page, or a title shows on two pages and another
        // on none (that's how sorting seemed to undo "Merge Duplicates").
        val tieBreak = if (merge) "MIN(rowid)" else "rowid"
        val sql = "SELECT *$copies FROM items WHERE $where$group ORDER BY $order, $tieBreak LIMIT $limit OFFSET $offset"
        if (!merge) return query(sql, args, signal)

        // All/genre/category lists repeatedly grouped their matches for every page.
        // Cache exact ordered prefixes: 75k rows per query, 100k total (1.2 MB of arrays).
        // A large All query leaves room for categories instead of evicting it on every visit.
        // MIN(rowid) also selects the representative used by the original grouped query.
        val grouped = "SELECT MIN(rowid), COUNT(*) FROM items WHERE $where$group ORDER BY $order, MIN(rowid)"
        val key = grouped + args.joinToString(separator = "", prefix = "|") { "${it.length}:$it" }
        val revision = browseCache.revision()
        if (!browseCache.readable(revision)) return query(sql, args, signal)
        val cached = browseCache.get(key)
        // Preserve cold first paint: materializing the bounded id list is only worthwhile
        // once the user starts paging, then it also serves revisits to the first page.
        if (cached == null && offset == 0) return query(sql, args, signal)
        val rows = cached ?: readableDatabase.rawQuery(
            "$grouped LIMIT ${VodBrowseCache.MAX_ENTRY_ROWS + 1}", args.toTypedArray(), signal
        ).use { cursor ->
            run {
                val size = minOf(cursor.count, VodBrowseCache.MAX_ENTRY_ROWS)
                val ids = LongArray(size)
                val counts = IntArray(size)
                var i = 0
                while (i < size && cursor.moveToNext()) {
                    signal?.throwIfCanceled()
                    ids[i] = cursor.getLong(0)
                    counts[i++] = cursor.getInt(1)
                }
                VodBrowseCache.Rows(ids, counts, cursor.count > size).also { browseCache.put(key, it, revision) }
            }
        }
        if (!browseCache.readable(revision) || (rows.hasMore && offset.toLong() + limit > rows.ids.size)) return query(sql, args, signal)
        val start = offset.coerceAtLeast(0).coerceAtMost(rows.ids.size)
        val end = (start.toLong() + limit.coerceAtLeast(0)).coerceAtMost(rows.ids.size.toLong()).toInt()
        if (start == end) return emptyList()
        val ids = (start until end).map { rows.ids[it] }
        // Materialize in cache order; IN itself does not preserve that order. Read row ids
        // alongside the rows rather than relying on a provider id being numeric or unique.
        val page = ArrayList<VodItem>(end - start)
        val byRow = HashMap<Long, VodItem>()
        readableDatabase.rawQuery("SELECT rowid AS browse_id, * FROM items WHERE rowid IN (${ids.joinToString(",")})", null, signal).use { cursor ->
            while (cursor.moveToNext()) {
                signal?.throwIfCanceled()
                byRow[cursor.getLong(0)] = cursor.toItem()
            }
        }
        for (i in start until end) byRow[rows.ids[i]]?.let { page += it.copy(copies = rows.copies[i]) }
        return if (browseCache.readable(revision)) page else query(sql, args, signal)
    }

    /** One title from outside the catalog (TMDB's trending list, a director's films) to look for. */
    data class TitlePick(val tmdbId: String?, val title: String, val year: Int?)

    /**
     * Tidy View: the catalog's copy of each of [picks] (with the pick's place), in the picks' order (by TMDB id, else the
     * same name within a year), one card per title, at most [limit]. Titles in [excludeCategories]
     * (hidden, locked, another playlist's) are left out; [playlist] keeps to one playlist.
     */
    fun inOrder(
        kind: VodKind,
        picks: List<TitlePick>,
        excludeCategories: Set<String>,
        playlist: String?,
        hideForeign: Boolean,
        limit: Int,
        signal: android.os.CancellationSignal? = null
    ): List<Pair<Int, VodItem>> = inOrderEach(kind, listOf(picks), excludeCategories, playlist, hideForeign, limit, signal).single()

    /**
     * [inOrder] for several lists at once (every director's films), each answered on its own: the
     * titles of all of them are read together instead of a few queries per list.
     */
    fun inOrderEach(
        kind: VodKind,
        lists: List<List<TitlePick>>,
        excludeCategories: Set<String>,
        playlist: String?,
        hideForeign: Boolean,
        limit: Int,
        signal: android.os.CancellationSignal? = null
    ): List<List<Pair<Int, VodItem>>> {
        // Read in a few batches (by TMDB id, then by name), not one query per pick: with the
        // playlist in the query, SQLite chose the playlist index and went through the whole
        // playlist for every pick (minutes on a big catalog). "+pl" keeps it on the id/name index.
        val extra = StringBuilder(" AND IFNULL(ad, 0) = 0")
        val extraArgs = ArrayList<String>()
        if (hideForeign) extra.append(" AND fl IS NULL")
        if (playlist != null) { extra.append(" AND +pl = ?"); extraArgs += playlist }
        val normsOf = lists.map { picks -> picks.map { normalize(it.title) } }
        fun readBy(column: String, keys: Collection<String>): Map<String, List<VodItem>> {
            val out = HashMap<String, MutableList<VodItem>>()
            keys.chunked(400).forEach { chunk ->
                signal?.throwIfCanceled()
                val marks = chunk.joinToString(",") { "?" }
                val args = ArrayList<String>(chunk.size + 3).apply { add(kind.key); addAll(chunk); addAll(extraArgs) }
                // Keyed by the stored column (not worked out again from the name).
                readableDatabase.rawQuery("SELECT * FROM items WHERE kind = ? AND $column IN ($marks)$extra",
                    args.toTypedArray(), signal).use { c ->
                    val at = c.getColumnIndexOrThrow(column)
                    while (c.moveToNext()) out.getOrPut(c.getString(at).orEmpty()) { ArrayList() } += c.toItem()
                }
            }
            return out
        }
        val byTmdb = readBy("tmdb", lists.flatMapTo(HashSet()) { picks -> picks.mapNotNull { it.tmdbId?.takeIf { t -> t.isNotBlank() } } })
        val byNorm = readBy("norm", normsOf.flatMapTo(HashSet()) { norms -> norms.filter { it.isNotEmpty() } })
        return lists.mapIndexed { at, picks -> matchPicks(picks, normsOf[at], byTmdb, byNorm, excludeCategories, limit) }
    }

    private fun matchPicks(
        picks: List<TitlePick>, norms: List<String>,
        byTmdb: Map<String, List<VodItem>>, byNorm: Map<String, List<VodItem>>,
        excludeCategories: Set<String>, limit: Int
    ): List<Pair<Int, VodItem>> {
        val out = ArrayList<Pair<Int, VodItem>>()
        val seenTmdb = HashSet<String>()
        val seenNames = HashSet<String>()
        for ((index, pick) in picks.withIndex()) {
            if (out.size >= limit) break
            val norm = norms[index]
            val tmdb = pick.tmdbId?.takeIf { it.isNotBlank() }
            if (norm.isEmpty() && tmdb == null) continue
            if ((tmdb != null && tmdb in seenTmdb) || (norm.isNotEmpty() && norm in seenNames)) continue
            val y = pick.year
            val sameName = if (norm.isEmpty()) emptyList() else byNorm[norm].orEmpty()
                .filter { y == null || it.year == null || it.year in (y - 1)..(y + 1) }
            val found = ((if (tmdb != null) byTmdb[tmdb].orEmpty() else emptyList()) + sameName)
                .distinctBy { it.uid }
                .take(40)
                .filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
            if (found.isEmpty()) continue
            // Prefer the copy the provider tied to the same TMDB title.
            val best = found.firstOrNull { tmdb != null && it.tmdbId == tmdb } ?: found.first()
            out += index to best.copy(copies = found.size)
            tmdb?.let { seenTmdb += it }
            best.tmdbId?.takeIf { it.isNotBlank() }?.let { seenTmdb += it }
            if (norm.isNotEmpty()) seenNames += norm
        }
        return out
    }

    /**
     * These titles by uid ("movie:<playlist>:<id>"), in that order. Ones that are gone, or that
     * [inOrder] would leave out now (hidden or locked groups, adult, another language), are skipped.
     */
    fun byUids(uids: List<String>, excludeCategories: Set<String>, hideForeign: Boolean): List<VodItem> {
        val found = HashMap<String, VodItem>()
        val extra = " AND IFNULL(ad, 0) = 0" + if (hideForeign) " AND fl IS NULL" else ""
        uids.mapNotNull { uid -> uid.split(':', limit = 3).takeIf { it.size == 3 } }
            .groupBy({ it[0] to it[1] }, { it[2] })
            .forEach { (source, ids) ->
                ids.distinct().chunked(400).forEach { chunk ->
                    query("SELECT * FROM items WHERE pl = ? AND kind = ? AND id IN (${chunk.joinToString(",") { "?" }})$extra",
                        listOf(source.second, source.first) + chunk).forEach { found[it.uid] = it }
                }
            }
        return uids.mapNotNull { uid ->
            found[uid]?.takeIf { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
        }
    }

    /** Movies with a TMDB id from the provider, newest first (for finding directors). */
    fun moviesWithTmdb(limit: Int): List<VodItem> =
        query("SELECT * FROM items WHERE kind = ? AND tmdb IS NOT NULL AND tmdb != '' AND IFNULL(ad, 0) = 0 GROUP BY tmdb ORDER BY MAX(added) DESC LIMIT $limit", arrayListOf(VodKind.MOVIE.key))

    /**
     * Titles matching [text]. Quick even with several big providers: the matches are found in
     * the small name index (not the whole table), titles that start with what was typed first
     * (an instant range in the index), then titles with every word anywhere in the name. Only
     * those are then read in full, merged and sorted. [signal] stops a search that's no longer
     * wanted (the next letter was typed).
     */
    fun search(
        kind: VodKind, text: String, excludeCategories: Set<String>, limit: Int = 300,
        sort: VodSort = VodSort.DEFAULT, merge: Boolean = true, signal: android.os.CancellationSignal? = null,
        hideForeign: Boolean = false
    ): List<VodItem> {
        val foreign = if (hideForeign) " AND fl IS NULL" else ""
        val words = normalizeWords(text)
        if (words.isEmpty()) return emptyList()
        try {
            val joined = words.joinToString("")
            val starts = rowids(
                "SELECT rowid FROM items WHERE kind = ? AND norm >= ? AND norm < ? LIMIT 1500",
                listOf(kind.key, joined, joined + "\uFFFF"), signal
            )
            val anywhere = rowids(
                "SELECT rowid FROM items WHERE kind = ? AND " + words.joinToString(" AND ") { "instr(norm, ?) > 0" } + " LIMIT 4000",
                listOf(kind.key) + words, signal
            )
            val ids = LinkedHashSet<Long>(starts).apply { addAll(anywhere) }
            if (ids.isEmpty()) return emptyList()
            val group = if (merge) " GROUP BY $DUP_KEY" else ""
            val copies = if (merge) ", COUNT(*) AS copies" else ""
            // Best first: what you typed at the start of the name, then the shortest names.
            val first = if (sort == VodSort.DEFAULT && starts.isNotEmpty()) "(rowid IN (${starts.joinToString(",")})) DESC, " else ""
            return query(
                "SELECT *$copies FROM items WHERE rowid IN (${ids.joinToString(",")})$foreign$group ORDER BY $first${sort.orderBy("length(name)")} LIMIT $limit",
                emptyList(), signal
            ).filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
        } catch (e: android.os.OperationCanceledException) {
            throw e
        } catch (e: Exception) {
            // Anything unexpected: the plain search, as before.
        }
        val where = StringBuilder("kind = ?")
        val args = arrayListOf(kind.key)
        words.forEach { w -> where.append(" AND norm LIKE ?"); args += "%$w%" }
        where.append(foreign)
        val group = if (merge) " GROUP BY $DUP_KEY" else ""
        val copies = if (merge) ", COUNT(*) AS copies" else ""
        return query("SELECT *$copies FROM items WHERE $where$group ORDER BY ${sort.orderBy("length(name)")} LIMIT $limit", args)
            .filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
    }

    /** Every copy of a title: same TMDB id, or same name and year (other quality, other provider). */
    /**
     * Every copy of [item] in every playlist: the same TMDB id, or the same name within a year
     * (the same rule that shows them as one card), so a copy without a TMDB id isn't missed.
     */
    fun versions(item: VodItem): List<VodItem> {
        val byTmdb = if (!item.tmdbId.isNullOrBlank()) query("SELECT * FROM items WHERE kind = ? AND tmdb = ?", arrayListOf(item.kind.key, item.tmdbId)) else emptyList()
        val norm = normalize(item.name)
        val ids = (byTmdb.mapNotNull { it.tmdbId?.takeIf { t -> t.isNotBlank() } } + listOfNotNull(item.tmdbId?.takeIf { it.isNotBlank() })).toSet()
        val years = (byTmdb + item).mapNotNull { it.year }.toSet()
        val byName = if (norm.isEmpty()) emptyList() else query("SELECT * FROM items WHERE kind = ? AND norm = ?", arrayListOf(item.kind.key, norm))
            .filter { v ->
                // Another TMDB id is another title (a remake); otherwise within a year, or no year.
                val t = v.tmdbId?.takeIf { it.isNotBlank() }
                (t == null || ids.isEmpty() || t in ids) &&
                    (v.year == null || years.isEmpty() || years.any { y -> v.year in (y - 1)..(y + 1) })
            }
        return (byTmdb + byName).distinctBy { it.uid }.ifEmpty { listOf(item) }
    }

    /**
     * Marks titles adult (ad = 1) or not (0) for Tidy View. Adult: in an adult group ([adultGroups],
     * category uids) or adult by name / genre text ([com.nuvio.tv.livetv.parental.ParentalControls.isAdultTitle]).
     * A title TMDB lists as a regular movie or show (the genre file has its TMDB id, or its name with
     * the same year) is never adult, wherever the provider put it. A title the genre file knows by
     * name only, or that matched a regular title for its poster, isn't adult by its name alone.
     * Titles not looked at yet (null) or only marked on import (2) are checked every time; everything
     * again when the adult groups, the genre file or these rules change. Returns titles changed.
     */
    fun tagAdultTitles(adultGroups: Set<String>): Int {
        val db = writableDatabase
        val hasFile = hasGenreFile()
        val keys = adultGroups.mapNotNull { uid ->
            uid.split(':', limit = 3).takeIf { it.size == 3 }?.let { "${it[1]}|${it[0]}|${it[2]}" }
        }.sorted()
        val inGroup = if (keys.isEmpty()) "0" else
            keys.joinToString(",", "((items.pl || '|' || items.kind || '|' || items.cat) IN (", "))") { "'" + it.replace("'", "''") + "'" }
        val fileStamp = if (!hasFile) "0" else db.rawQuery("SELECT rowid, tmdb FROM tidy_genres ORDER BY rowid DESC LIMIT 1", null).use { c ->
            if (c.moveToFirst()) "${c.getLong(0)}:${c.getString(1)}" else "0"
        }
        val prefs = appContext.getSharedPreferences("vod_adult_marks", Context.MODE_PRIVATE)
        val stamp = "$ADULT_RULES|$fileStamp|${keys.hashCode()}"
        val full = prefs.getString("stamp", null) != stamp
        val tmdbHit = "EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind AND items.tmdb IS NOT NULL AND items.tmdb != '' AND g.tmdb = items.tmdb)"
        val sure = if (!hasFile) "0" else
            """($tmdbHit OR (items.norm != '' AND items.year IS NOT NULL AND EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind
                AND g.norm = items.norm AND g.year BETWEEN items.year - 1 AND items.year + 1)))"""
        val known = if (!hasFile) "0" else
            """($tmdbHit OR (items.norm != '' AND EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind AND g.norm = items.norm
                AND (items.year IS NULL OR g.year IS NULL OR g.year BETWEEN items.year - 1 AND items.year + 1))))"""
        val matched = """EXISTS (SELECT 1 FROM matches m WHERE m.uid = items.kind || ':' || items.pl || ':' || items.id
            AND (m.meta LIKE '%"id":"tt%' OR m.meta LIKE '%"id":"tmdb%' OR m.meta LIKE '%"im":"tt%'))"""
        val which = if (full) "ad IS NULL OR ad != 0 OR $inGroup" else "ad IS NULL OR ad = 2 OR (ad = 1 AND NOT $inGroup)"
        val todo = ArrayList<Pair<Long, Boolean>>()
        db.rawQuery("SELECT rowid, name, genre, ad, $sure, $known OR $matched, $inGroup FROM items WHERE $which", null).use { c ->
            while (c.moveToNext()) {
                val adult = c.getInt(4) != 1 && (c.getInt(6) == 1 ||
                    com.nuvio.tv.livetv.parental.ParentalControls.isAdultTitle(c.getString(1), c.getString(2), c.getInt(5) == 1))
                val now = if (c.isNull(3)) -1 else c.getInt(3)
                if (now != (if (adult) 1 else 0)) todo += c.getLong(0) to adult
            }
        }
        if (todo.isNotEmpty()) mutateBrowseCache {
            db.beginTransaction()
            try {
                db.compileStatement("UPDATE items SET ad = ? WHERE rowid = ?").use { st ->
                    for ((row, isAdult) in todo) {
                        st.clearBindings(); st.bindLong(1, if (isAdult) 1L else 0L); st.bindLong(2, row); st.executeUpdateDelete()
                    }
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        if (full) prefs.edit().putString("stamp", stamp).apply()
        return todo.size
    }

    /** A title's adult mark (null = not checked yet). */
    fun adultMark(kind: VodKind, playlistId: String, id: String): Boolean? =
        readableDatabase.rawQuery("SELECT ad FROM items WHERE kind = ? AND pl = ? AND id = ?", arrayOf(kind.key, playlistId, id)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) != 0 else null
        }

    /** Category names by id, for describing versions. */
    fun categoryNames(playlistId: String, kind: VodKind): Map<String, String> {
        val out = HashMap<String, String>()
        readableDatabase.rawQuery("SELECT id, name FROM categories WHERE pl = ? AND kind = ?", arrayOf(playlistId, kind.key)).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getString(1)
        }
        return out
    }

    fun byTmdb(kind: VodKind, tmdbId: String): List<VodItem> =
        query("SELECT * FROM items WHERE kind = ? AND tmdb = ?", arrayListOf(kind.key, tmdbId))

    fun byTitle(kind: VodKind, title: String): List<VodItem> =
        query("SELECT * FROM items WHERE kind = ? AND norm = ?", arrayListOf(kind.key, normalize(title)))

    fun item(playlistId: String, kind: VodKind, id: String): VodItem? =
        query("SELECT * FROM items WHERE pl = ? AND kind = ? AND id = ?", arrayListOf(playlistId, kind.key, id)).firstOrNull()

    private fun query(sql: String, args: List<String>, signal: android.os.CancellationSignal? = null): List<VodItem> {
        val out = ArrayList<VodItem>()
        readableDatabase.rawQuery(sql, args.toTypedArray(), signal).use { c -> while (c.moveToNext()) {
            signal?.throwIfCanceled()
            out += c.toItem()
        } }
        return out
    }

    private fun rowids(sql: String, args: List<String>, signal: android.os.CancellationSignal?): List<Long> {
        val out = ArrayList<Long>()
        readableDatabase.rawQuery(sql, args.toTypedArray(), signal).use { c -> while (c.moveToNext()) out += c.getLong(0) }
        return out
    }

    private fun Cursor.toItem(): VodItem = VodItem(
        playlistId = getString(getColumnIndexOrThrow("pl")),
        kind = if (getString(getColumnIndexOrThrow("kind")) == VodKind.SERIES.key) VodKind.SERIES else VodKind.MOVIE,
        id = getString(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        icon = getStringOrNull("icon"),
        categoryId = getString(getColumnIndexOrThrow("cat")),
        ext = getStringOrNull("ext"),
        tmdbId = getStringOrNull("tmdb"),
        year = getColumnIndexOrThrow("year").let { i -> if (isNull(i)) null else getInt(i) },
        rating = getStringOrNull("rating"),
        addedSec = getLong(getColumnIndexOrThrow("added")),
        genre = getColumnIndex("genre").takeIf { it >= 0 }?.let { i -> if (isNull(i)) null else getString(i) },
        copies = getColumnIndex("copies").takeIf { it >= 0 }?.let { i -> getInt(i) } ?: 1,
        stalkerRef = getStringOrNull("stalker_ref")?.let(com.nuvio.stalker.StalkerStreamRef::decode),
        stalkerSeriesVariant = getStringOrNull("stalker_variant"),
        providerPlot = getStringOrNull("provider_plot"),
        providerDurationSeconds = getColumnIndexOrThrow("provider_duration").let { i -> if (isNull(i)) null else getLong(i) },
        tidyGenres = getColumnIndex("tg").takeIf { it >= 0 }?.let { i -> if (isNull(i)) null else getInt(i) }
    )

    private fun Cursor.getStringOrNull(col: String): String? =
        getColumnIndexOrThrow(col).let { i -> if (isNull(i)) null else getString(i) }

    companion object {
        /** Goes up when the adult rules change, so every title's adult mark is worked out again. */
        private const val ADULT_RULES = 2

        /** Lower case, letters and digits only, with years and quality tags taken out. */
        fun normalize(s: String): String = normalizeWords(s).joinToString("")

        /** A title's key for its original language: the same for every copy (as Merge duplicates). */
        fun languageKey(item: VodItem): String =
            item.kind.key + (item.tmdbId?.takeIf { it.isNotEmpty() }?.let { "t$it" } ?: ("n" + normalize(item.name) + "|" + (item.year?.toString() ?: "")))

        /** Made in a language other than English ("" = not known: shown). */
        fun isForeignLanguage(lang: String): Boolean = lang.isNotBlank() && !lang.equals("en", ignoreCase = true)

        private val PREFIX = Regex("""^(\[[^\]]*\]|\|[^|]*\||[A-Z]{2,4}\s*[-|:]\s+)+""")
        // Built once: building a pattern is slow, and these run for every title on screen.
        private val YEAR_IN_BRACKETS_TRAIL = Regex("""\s*\((19|20)\d{2}\)""")
        private val YEAR_AT_END = Regex("""\s*[-|]\s*(19|20)\d{2}\s*$""")
        private val QUALITY_AT_END = Regex("""(?i)\s*[\[(]?\b(4k|uhd|fhd|hd|sd|1080p|720p|2160p|hdr|multi|multi-?sub|vostfr|dub|sub)\b[\])]?\s*$""")
        private val YEAR_WORD = Regex("""(19|20)\d{2}""")
        private val YEAR_ANYWHERE = Regex("""\b(19|20)\d{2}\b""")
        private val YEAR_IN_BRACKETS = Regex("""\((19|20)\d{2}\)""")
        private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

        /** Cleaned titles already worked out, by provider title (the same names come up again and again). */
        private val displayTitles = com.nuvio.tv.livetv.data.boundedCache<String, String>(5_000)
        private val NOISE = Regex("""\b(4k|uhd|fhd|hd|sd|1080p|720p|2160p|multi|sub|dub|vostfr)\b""")

        /**
         * The title without the provider's decorations: language / country / service tags in
         * front ("EN - ", "|EN| ", "[US] ", "NF - "), a year in brackets, and quality tags.
         * "EN  - Coyote vs. Acme (2026) 4K" becomes "Coyote vs. Acme".
         */
        /** Every provider's learned title tags, lower case. */
        @Volatile var knownPrefixes: Set<String> = emptySet()
            set(value) { field = value; displayTitles.clear() }

        private val SEGMENT = Regex("""^\s*(.{1,30}?)\s*(?:\s[-–—|]\s|\s?\|\s?|:\s)""")

        /** The bit before the first separator, lower case, or null. */
        internal fun leadingSegment(name: String): String? =
            SEGMENT.find(name)?.groupValues?.get(1)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

        /**
         * Looks like a provider tag even without learning it: one short "word" (no spaces),
         * mostly capitals, digits or symbols, like "4K-D+", "4k-NF", "EN", "NF", "UHD-DV".
         * Real titles ("Spider-Man", "Mission: Impossible") don't fit.
         */
        private fun looksLikeTag(segment: String): Boolean {
            val t = segment.trim()
            if (t.length !in 2..12 || t.any { it.isWhitespace() }) return false
            if (t.all { it.isDigit() }) return false // "2001 - A Space Odyssey"
            val upper = t.count { it.isUpperCase() }
            val lower = t.count { it.isLowerCase() }
            return upper >= lower && t.any { it.isLetterOrDigit() }
        }

        private fun stripTags(s: String): String {
            var out = s.trim()
            repeat(3) {
                val m = SEGMENT.find(out) ?: return out
                val seg = m.groupValues[1].trim()
                if (seg.lowercase() in knownPrefixes || looksLikeTag(seg)) {
                    val rest = out.substring(m.range.last + 1).trim()
                    if (rest.isBlank()) return out
                    // Only a year left after it ("X-Men - (2000)", "W.E. - (2011)"): that was the title.
                    if (rest.replace(YEAR_IN_BRACKETS, " ").none { it.isLetterOrDigit() }) return out
                    out = rest
                } else return out
            }
            return out
        }

        fun displayTitle(s: String): String {
            displayTitles[s]?.let { return it }
            return cleanTitle(s).also { displayTitles[s] = it }
        }

        /**
         * Names written with dots instead of spaces, the way file names often are
         * ("EN-TOP -181.Mad.Max.Fury.Road.2015"): spaces back, a "TOP -181" list number in
         * front and the year at the end taken off, so it reads "Mad Max Fury Road" (the year is
         * still used for sorting). Other names are left as they are.
         */
        private fun undotted(s: String): String {
            if (DOTTED_WORDS.findAll(s).count() < 2 || s.count { it == ' ' } > s.count { it == '.' }) return s
            var t = s.replace(DOT_BETWEEN, " ").trim()
            t = t.replace(TOP_LIST_NUMBER, "").trim()
            val y = TRAILING_BARE_YEAR.find(t)
            if (y != null && t.substring(0, y.range.first).any { it.isLetter() }) t = t.substring(0, y.range.first).trim()
            return t.ifBlank { s }
        }
        private val DOTTED_WORDS = Regex("""[\p{L}\p{N}]\.[\p{L}]""")
        private val DOT_BETWEEN = Regex("""(?<=[\p{L}\p{N}])\.(?=[\p{L}\p{N}])""")
        private val TOP_LIST_NUMBER = Regex("""(?i)^\s*(?:[a-z]{2,4}\s*-\s*)?top\s*[-#]?\s*\d{0,4}\s*[-.:)]?\s*""")
        private val TRAILING_BARE_YEAR = Regex("""\s(?:19|20)\d{2}\s*$""")

        private fun cleanTitle(raw: String): String {
            val s = undotted(raw)
            var t = stripTags(s).replace(PREFIX, "")
                .replace(YEAR_IN_BRACKETS_TRAIL, "")
                .replace(YEAR_AT_END, "")
                // "(Kor Sub)", "(EN Subs)", "(CAM)", "(Telesync)": a whole bracket, before the
                // quality tags below took just "Sub)" off and left "Barbie (Kor".
                .replace(BRACKET_TAG) { m -> if (BRACKET_RELEASE.containsMatchIn(m.value)) " " else m.value }
                .trim()
            // Quality tags at the end, several deep: "Elf 4K [4K]" (a provider writes both) is "Elf".
            repeat(3) { t = t.replace(QUALITY_AT_END, "").trim() }
            // A name in another script after the English one ("Honeymoonish شهر زي العسل"): the English one.
            if (t.any { it in 'A'..'Z' || it in 'a'..'z' }) t = t.replace(TRAILING_OTHER_SCRIPT, "").trim().ifBlank { t }
            // More of the decorations other IPTV apps take off (OwnTV's title cleaner): flags,
            // tags in brackets ("[MULTI-SUB]", "(VOSTFR)"), release words anywhere ("WEB-DL",
            // "x265", "5.1"), and a capital language tag at the very end ("Movie FR").
            // Never down to nothing.
            val before = t
            t = t.replace(EMOJI_FLAG, " ")
                .replace(BRACKET_TAG) { m -> if (RELEASE_WORDS.containsMatchIn(m.value) || SHORT_CAPS.matches(m.value)) " " else m.value }
                .replace(RELEASE_WORDS, " ")
                .replace(TRAILING_LANG_TAG, "")
                .replace(MULTI_SPACE, " ")
                .trim()
                .trim('-', '–', '—', '|', ':', '.', '_', ' ')
            if (t.isBlank() || t.none { it.isLetterOrDigit() }) t = before
            return t.ifBlank { s.trim() }
        }

        private val EMOJI_FLAG = Regex("[\\x{1F1E6}-\\x{1F1FF}]")
        private val BRACKET_TAG = Regex("""[\[{(][^\[\]{}()]*[\]})]""")
        private val SHORT_CAPS = Regex("""[\[{(]\s*[A-Z]{2,4}\s*[\]})]""")
        /** Words that make a bracket a release note, never part of the name ("(EN Subs)", "(CAM)"). */
        private val BRACKET_RELEASE = Regex("""(?i)^[\[{(]\s*(?:[a-z]{2,3}\s*)?(?:subs?|subtitled|cam|telesync|ts|hdts|hdcam|screener|scr|v)\s*(?:[a-z]{2,3})?\s*[\]})]$""")
        /** Arabic, Hebrew, Cyrillic, Greek, Devanagari, Thai, CJK and Hangul letters at the end of a name. */
        private val TRAILING_OTHER_SCRIPT = Regex("""[\s(（]*[\u0370-\u03FF\u0400-\u04FF\u0590-\u05FF\u0600-\u06FF\u0900-\u097F\u0E00-\u0E7F\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF][\u0370-\u03FF\u0400-\u04FF\u0590-\u05FF\u0600-\u06FF\u0900-\u097F\u0E00-\u0E7F\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF\s\p{P})）]*$""")
        private val RELEASE_WORDS = Regex(
            "(?i)\\b(uhd|fhd|hevc|h\\.?265|h\\.?264|x265|x264|hdr10\\+?|hdr|dolby\\s+vision|atmos|" +
                "multi[- ]?subs?|multisub|dual[- ]?audio|remux|web[- ]?dl|webrip|bluray|blu-ray|bdrip|dvdrip|hdrip|" +
                "vostfr|vost|subbed|dubbed|dublado|legendado|truefrench|hdlight|" +
                "10bit|8bit|60fps|50fps|aac|e?ac3|dts|ddp|[257]\\.1|hdtc|hdcam|camrip|1080p|720p|2160p|480p)\\b"
        )
        private val TRAILING_LANG_TAG = Regex("""\s+(?:FR|EN|DE|ES|PT|NL|PL|TR|AR|RU|LAT|SUB|DUB|MULTI)$""")
        private val MULTI_SPACE = Regex("""\s{2,}""")

        private val TRAILING_EXTRA = setOf("uk", "us", "usa", "au", "aus", "ca", "nz", "ie", "gb", "de", "fr", "es", "it", "nl")

        /**
         * The core of a title for loose matching: cleaned of provider tags, with a trailing year
         * or country tag dropped. "EN - Big Brother UK 2023" and "Big Brother (2023)" both
         * become "bigbrother" (the year is then compared separately).
         */
        fun coreKey(name: String): String {
            val words = normalizeWords(displayTitle(name)).toMutableList()
            while (words.size > 1) {
                val last = words.last()
                if (last in TRAILING_EXTRA || YEAR_WORD.matches(last)) words.removeAt(words.lastIndex) else break
            }
            return words.joinToString("")
        }

        /** A year in a provider title ("Big Brother UK 2023"), if any. */
        fun yearInTitle(name: String): Int? = YEAR_ANYWHERE.findAll(name).lastOrNull()?.value?.toIntOrNull()

        /** The latest believable release year (next year, for titles listed early). */
        fun latestYear(): Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1

        /**
         * A title's release year from its name, for sorting: only a year the provider added to
         * the name, in brackets ("Movie (2018)") or at the end ("Movie - 2018", "Movie 2018").
         * A number that's part of the title ("2038 Origin Unknown", "1917", "2001: A Space
         * Odyssey") isn't one, and neither is a year still to come.
         */
        fun releaseYearInName(name: String): Int? {
            val latest = latestYear()
            YEAR_IN_BRACKETS.findAll(name).lastOrNull()?.value?.trim('(', ')')?.toIntOrNull()
                ?.takeIf { it <= latest }?.let { return it }
            // At the end, after the title (quality tags like "4K" or "1080p" set aside).
            var rest = name.trim()
            repeat(3) { rest = rest.replace(QUALITY_AT_END, "").trim() }
            val m = TRAILING_YEAR.find(rest) ?: return null
            val before = rest.substring(0, m.range.first).trim()
            // Something has to come before it (a title that's only a year is a title).
            if (before.none { it.isLetter() }) return null
            return m.groupValues[1].toIntOrNull()?.takeIf { it <= latest }
        }

        private val TRAILING_YEAR = Regex("""(?:^|[\s\-|:,.])((?:19|20)\d{2})\s*$""")

        /**
         * A cleaned title without the release year some providers put at the end with just a
         * space ("Troll 2 2025" -> "Troll 2"), or null when it doesn't end with one. Only used as
         * a second try when looking a title up: "Wonder Woman 1984" is a real name.
         */
        fun withoutTrailingYear(title: String): String? {
            val m = TRAILING_YEAR.find(title.trim()) ?: return null
            val year = m.groupValues[1].toIntOrNull() ?: return null
            if (year > latestYear()) return null
            val before = title.trim().substring(0, m.range.first).trim().trimEnd('-', '–', '—', '|', ':', ',', '.').trim()
            return before.takeIf { b -> b.length >= 2 && b.any { it.isLetter() } }
        }

        fun normalizeWords(s: String): List<String> =
            s.replace(PREFIX, "")
                .replace(YEAR_IN_BRACKETS, " ")
                .lowercase()
                .replace(NOISE, " ")
                .split(NON_WORD)
                .filter { it.isNotBlank() }
    }
}
