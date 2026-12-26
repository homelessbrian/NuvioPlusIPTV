package com.nuvio.tv.livetv.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgProgram
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The TV guide on the device, TiviMate style: every listing is stored here after a guide
 * update, and the app reads only the hours it needs (what's on screen, plus a margin), so Live
 * TV opens straight away however big the guide is, and uses far less memory.
 *
 * Each listing is stored once, under the guide channel it came from ([GUIDE_CH]: one row per
 * guide file + channel id in it). Playlist channels only point at a guide channel ([CHAN]), with
 * their own time shift. So:
 *  - a guide file that hasn't changed isn't read again (its listings are already here);
 *  - channels sharing a guide channel (HD / SD / backups, the same channel in two playlists)
 *    share one copy of its listings instead of each having their own;
 *  - changing which guide a channel uses is a one-row change, nothing is copied.
 * Before, every guide update wrote the whole guide to a working table, copied it per playlist
 * channel, deleted the working copy and then rewrote the database file to give the space back.
 */
@Singleton
class EpgDatabase @Inject constructor(@ApplicationContext context: Context) :
    SQLiteOpenHelper(context, "livetv_guide2.db", null, 4) {

    /**
     * Goes up whenever listings are written or removed: things worked out from the guide (Sports'
     * channel search) can tell they still hold without reading it again.
     */
    private val _writeEvents = MutableStateFlow(1L)
    internal val writeEvents = _writeEvents.asStateFlow()
    @Volatile var changes: Long = 1L
        private set(value) { synchronized(_writeEvents) {
            field = maxOf(field + 1, value)
            _writeEvents.value = field
        } }

    init {
        // Readers don't wait for writers: the guide stays readable (scrolling, catch-up) while a
        // guide update is being stored, instead of stalling until it finishes.
        setWriteAheadLoggingEnabled(true)
        // The guide as earlier versions stored it (a copy of the listings for every playlist
        // channel). It's only a copy of what the guide files say, so it's simply removed, which
        // gives its space back at once; the guide is read from the saved guide files once more.
        runCatching { context.deleteDatabase("livetv_guide.db") }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE listings (
                gid INTEGER NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
                descr TEXT, cat TEXT, ep TEXT, icon TEXT, year INTEGER, people TEXT, provider_id TEXT, provider_source TEXT,
                english_title TEXT, only_non_english INTEGER NOT NULL DEFAULT 0)"""
        )
        // The only index: a guide channel's listings in time order. Listings arrive a guide
        // channel at a time, so it grows in step with the table (cheap to keep up to date).
        db.execSQL("CREATE INDEX listings_gid_start ON listings(gid, start)")
        db.execSQL(
            """CREATE TABLE guide_ch (
                gid INTEGER PRIMARY KEY AUTOINCREMENT, src TEXT NOT NULL, xid TEXT NOT NULL,
                cnt INTEGER NOT NULL DEFAULT 0, last_stop INTEGER NOT NULL DEFAULT 0,
                placeholders INTEGER NOT NULL DEFAULT 0, state INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX guide_ch_src_xid ON guide_ch(src, xid)")
        db.execSQL("CREATE INDEX guide_ch_state ON guide_ch(state)")
        db.execSQL("CREATE TABLE guide_src (src TEXT PRIMARY KEY, stamp TEXT NOT NULL, made INTEGER NOT NULL, listed INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE guide_src_channels (src TEXT NOT NULL, xid TEXT NOT NULL, names TEXT, icon TEXT, extra INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX guide_src_channels_src ON guide_src_channels(src)")
        db.execSQL("CREATE TABLE chan (ch TEXT PRIMARY KEY, gid INTEGER NOT NULL, sh INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX chan_gid ON chan(gid)")
        db.execSQL("CREATE TABLE auto (ch TEXT PRIMARY KEY, source TEXT NOT NULL, xmltv TEXT NOT NULL)")
        db.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Add archive identifiers without discarding any cached guide or channel assignments.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE listings ADD COLUMN provider_id TEXT")
            db.execSQL("ALTER TABLE listings ADD COLUMN provider_source TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE listings ADD COLUMN english_title TEXT")
            db.execSQL("ALTER TABLE listings ADD COLUMN only_non_english INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            // The previous parser could store a localized sports heading as the English alternative.
            // Keep the guide live while each retained XMLTV file is read again for its other titles.
            db.execSQL("UPDATE guide_src SET stamp = ''")
        }
    }

    /** A playlist channel's guide: a guide file ([sourceId]), a channel in it, and how far its times are moved. */
    class GuideLink(val sourceId: String, val xmltvId: String, val shiftMs: Long = 0L)

    // ------------------------------------------------------------ fingerprint, revision

    /** Stores the fingerprint, and its parts (or clears stale parts), inside the caller's transaction. */
    private fun putFingerprint(db: SQLiteDatabase, fingerprint: String, parts: String?, listingsChanged: Boolean = true) {
        if (listingsChanged) putRevision(db)
        db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "fingerprint"); put("v", fingerprint) },
            SQLiteDatabase.CONFLICT_REPLACE)
        if (parts != null) {
            db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "parts"); put("v", parts) },
                SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            db.delete("meta", "k = ?", arrayOf("parts"))
        }
    }

    /** What the stored guide was built from, in parts, or null. */
    fun parts(): String? =
        readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'parts'", null).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /**
     * A stamp for the stored listings that changes with every write and, unlike [changes], is kept
     * in the database: what Sports works out from the guide can be saved and used again after a
     * restart, as long as the guide is the same.
     */
    fun revision(): Long {
        val at = changes
        revCache?.let { (c, r) -> if (c == at) return r }
        fun read(): Long? = readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'rev'", null).use { c ->
            if (c.moveToFirst()) c.getString(0)?.toLongOrNull() else null
        }
        val r = read() ?: run {
            writableDatabase.insertWithOnConflict("meta", null, ContentValues().apply {
                put("k", "rev"); put("v", newRevision().toString())
            }, SQLiteDatabase.CONFLICT_IGNORE)
            read() ?: 0L
        }
        if (changes == at) revCache = at to r
        return r
    }

    @Volatile private var revCache: Pair<Long, Long>? = null

    private class SourceRevision(val previous: Long, val starts: List<LongRange>)
    private val sourceRevisions = LinkedHashMap<Long, SourceRevision>()

    /**
     * Changed listing start times between two revisions, or null when any step could have
     * changed the entire guide. A matcher only uses this for caches kept in this process.
     */
    internal fun changedSourceStarts(previous: Long, current: Long): List<LongRange>? =
        synchronized(sourceRevisions) {
            val starts = ArrayList<LongRange>()
            var rev = current
            while (rev != previous) {
                val update = sourceRevisions[rev] ?: return@synchronized null
                starts.addAll(update.starts)
                rev = update.previous
            }
            starts
        }

    /** A new [revision], inside the caller's transaction. */
    private fun putRevision(db: SQLiteDatabase, sourceStarts: List<LongRange>? = null) {
        val next = newRevision()
        if (sourceStarts != null) {
            val previous = db.rawQuery("SELECT v FROM meta WHERE k = 'rev'", null).use { c ->
                if (c.moveToFirst()) c.getString(0)?.toLongOrNull() else null
            }
            if (previous != null) synchronized(sourceRevisions) {
                sourceRevisions[next] = SourceRevision(previous, sourceStarts)
                if (sourceRevisions.size > 8) sourceRevisions.remove(sourceRevisions.keys.first())
            }
        }
        db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "rev"); put("v", next.toString()) },
            SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Indexed first/last listing per linked guide channel, including every alias time shift. */
    private fun linkedSourceStarts(db: SQLiteDatabase, source: String): LongRange? = db.rawQuery(
        """
        SELECT MIN((SELECT start FROM listings WHERE gid = g.gid ORDER BY start LIMIT 1) +
                   (SELECT MIN(sh) FROM chan WHERE gid = g.gid)),
               MAX((SELECT start FROM listings WHERE gid = g.gid ORDER BY start DESC LIMIT 1) +
                   (SELECT MAX(sh) FROM chan WHERE gid = g.gid))
        FROM guide_ch AS g WHERE src = ? AND state IN ($LIVE, $EMPTIED)
        """.trimIndent(), arrayOf(source)
    ).use { c -> if (c.moveToFirst() && !c.isNull(0) && !c.isNull(1)) c.getLong(0)..c.getLong(1) else null }

    private fun newRevision(): Long = kotlin.random.Random.nextLong().let { if (it == 0L) 1L else it }

    /**
     * The first and last stored title of every guide channel a playlist channel points at: enough to see what
     * alphabets the guide is written in, without reading it all.
     */
    fun forEachChannelTitle(onTitle: (String) -> Unit) {
        val db = readableDatabase
        val gids = db.rawQuery("SELECT DISTINCT gid FROM chan ORDER BY gid", null)
            .use { c -> ArrayList<Long>(c.count).also { while (c.moveToNext()) it += c.getLong(0) } }
        // A few hundred at a time, so an answer never needs a second read of the database.
        for (batch in gids.chunked(400)) {
            val these = "WHERE gid IN (${batch.joinToString(",")}) GROUP BY gid"
            db.rawQuery("SELECT title FROM listings WHERE rowid IN " +
                "(SELECT min(rowid) FROM listings $these UNION SELECT max(rowid) FROM listings $these)", null
            ).use { c -> while (c.moveToNext()) onTitle(c.getString(0)) }
        }
    }

    fun fingerprint(): String? =
        readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'fingerprint'", null).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    fun hasPendingTitleMigration(): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM guide_src WHERE stamp = '' LIMIT 1", null
    ).use { it.moveToFirst() }

    // ------------------------------------------------------------ reading

    /** A playlist channel and the guide channel it points at. */
    private class Link(val ch: String, val gid: Long, val sh: Long)

    /**
     * Which guide channel each of these playlist channels points at ([keys] null: every channel).
     *
     * Read in pages small enough to come back in one go: a big playlist's channel list read in one
     * query is fetched in several pieces, and a guide update rewriting the list between pieces made
     * the next piece fail ("Couldn't read row … from CursorWindow"), closing the app. If the list
     * changed while it was being read (or a read still failed), it's read again.
     */
    private fun links(keys: Collection<String>?): List<Link> =
        readStableLinks(emptyList()) { readLinks(keys) }

    private inline fun <T : Any> readStableLinks(fallback: T, read: () -> T): T {
        repeat(LINK_READ_TRIES) { attempt ->
            val at = changes
            val got = try {
                read()
            } catch (cancelled: java.util.concurrent.CancellationException) {
                throw cancelled
            } catch (e: IllegalStateException) {
                null
            } catch (e: android.database.sqlite.SQLiteException) {
                null
            }
            if (got != null && changes == at) return got
            if (attempt < LINK_READ_TRIES - 1) Thread.sleep(LINK_READ_RETRY_MS)
        }
        // Still changing: the last complete read (or nothing this time) rather than closing the app.
        return try {
            read()
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            fallback
        } catch (_: android.database.sqlite.SQLiteException) {
            fallback
        }
    }

    private val hasListingSql = """EXISTS (SELECT 1 FROM listings l WHERE l.gid = c.gid
        AND l.start >= ? - c.sh AND l.stop > ? - c.sh)"""

    /** Classify only the selected group, without decoding programme objects. */
    internal fun listedKeys(atMs: Long, keys: List<String>, checkpoint: () -> Unit = {}): Set<String> {
        val earliest = (atMs - MAX_SHOW_MS - 3 * HOUR_MS).toString()
        return buildSet {
            for (page in keys.asSequence().chunked(400)) {
                checkpoint()
                val marks = page.joinToString(",") { "?" }
                val sql = "SELECT c.ch FROM chan c WHERE c.ch IN ($marks) AND $hasListingSql"
                readableDatabase.rawQuery(sql, arrayOf(*page.toTypedArray(), earliest, atMs.toString())).use { cursor ->
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }
        }
    }

    internal data class StoredCoverage(val hasListings: Boolean, val matchedWithListings: Int)

    /**
     * Same indexed eligibility test as nowNext, including future-only and shifted channels.
     * A fresh guide only needs proof of one listing. When the hole check is due, count
     * aliases separately, in interruptible pages, without reading titles or building lists.
     * A changed revision is inconclusive, never evidence of a missing guide.
     */
    internal fun storedCoverage(
        atMs: Long, countMatches: Boolean, checkpoint: () -> Unit = {}
    ): StoredCoverage? {
        val revision = changes
        val args = arrayOf((atMs - MAX_SHOW_MS - 3 * HOUR_MS).toString(), atMs.toString())
        val eligible = hasListingSql
        var after = 0L
        var any = false
        var matched = 0
        val auto = if (countMatches) "EXISTS (SELECT 1 FROM auto a WHERE a.ch = c.ch)" else "0"
        // Keep LIMIT inside the subquery so even a completely expired guide yields
        // the connection between pages. The first page is small on a warm guide.
        val page = if (countMatches) LINK_PAGE else 128
        val query = """SELECT c.rowid, $eligible, $auto FROM
            (SELECT rowid AS rowid, ch, gid, sh FROM chan WHERE rowid > ? ORDER BY rowid LIMIT $page) c
            ORDER BY c.rowid"""
        while (true) {
            checkpoint()
            if (revision != changes) return null
            var rows = 0
            readableDatabase.rawQuery(query, arrayOf(*args, after.toString())).use { cursor ->
                while (cursor.moveToNext()) {
                    rows++
                    after = cursor.getLong(0)
                    if (cursor.getInt(1) == 0) continue
                    any = true
                    if (!countMatches) break
                    if (cursor.getInt(2) != 0) matched++
                }
            }
            if (rows < page || (any && !countMatches)) break
        }
        checkpoint()
        return StoredCoverage(any, matched).takeIf { revision == changes }
    }

    private inline fun forEachLinkRow(columns: String, consume: (Cursor) -> Unit) {
        val db = readableDatabase
        var after = 0L
        while (true) {
            var read = 0
            db.rawQuery(
                "SELECT rowid, $columns FROM chan WHERE rowid > ? ORDER BY rowid LIMIT $LINK_PAGE",
                arrayOf(after.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    after = c.getLong(0)
                    consume(c)
                    read++
                }
            }
            if (read < LINK_PAGE) break
        }
    }

    private fun readLinks(keys: Collection<String>?): List<Link> {
        val out = ArrayList<Link>()
        if (keys == null) {
            forEachLinkRow("ch, gid, sh") { c -> out += Link(c.getString(1), c.getLong(2), c.getLong(3)) }
        } else {
            val db = readableDatabase
            keys.distinct().chunked(400).forEach { part ->
                db.rawQuery("SELECT ch, gid, sh FROM chan WHERE ch IN (" + part.joinToString(",") { "?" } + ")", part.toTypedArray()).use { c ->
                    while (c.moveToNext()) out += Link(c.getString(0), c.getLong(1), c.getLong(2))
                }
            }
        }
        return out
    }

    /**
     * Channels that share a time shift, by guide channel: each guide channel is read once and its
     * listings handed to every channel pointing at it.
     */
    private class Group(val shiftMs: Long, val byGid: Map<Long, List<String>>)

    private fun groups(links: List<Link>): List<Group> =
        links.groupBy { it.sh }.map { (sh, list) ->
            val byGid = HashMap<Long, MutableList<String>>()
            list.forEach { byGid.getOrPut(it.gid) { ArrayList(1) } += it.ch }
            Group(sh, byGid)
        }

    /**
     * Every channel's guide channel, grouped. Searches across the whole guide (Sports, Calendar)
     * come in bursts of many small ones, so the last answer is kept for as long as nothing has
     * been written, and only as long as memory allows (it's let go when memory runs short).
     */
    private fun allGroups(): List<Group> {
        val at = changes
        allGroupsCache?.let { (stamp, ref) -> if (stamp == at) ref.get()?.let { return it } }
        val built = readStableLinks(emptyList()) { readAllGroups() }
        if (changes == at && !PlaybackMemory.compact.value) allGroupsCache = at to java.lang.ref.SoftReference(built)
        return built
    }

    /**
     * Every channel's guide channel, grouped as it's read a page at a time: no list of every
     * link is built first (on huge playlists that list and the groups made from it were both in
     * memory at once, right after a guide update).
     */
    private fun readAllGroups(): List<Group> {
        val byShift = LinkedHashMap<Long, HashMap<Long, MutableList<String>>>()
        forEachLinkRow("ch, gid, sh") { c ->
            byShift.getOrPut(c.getLong(3)) { HashMap() }.getOrPut(c.getLong(2)) { ArrayList(1) } += c.getString(1)
        }
        return byShift.map { (sh, byGid) -> Group(sh, byGid) }
    }

    /** Read requested links directly into their identity groups in bounded, cancellable pages. */
    private fun nowNextGroups(keys: Collection<String>, checkpoint: (() -> Unit)?): List<Group> {
        val byShift = LinkedHashMap<Long, HashMap<Long, MutableList<String>>>()
        val db = readableDatabase
        val batch = ArrayList<String>(400)
        fun readBatch() {
            checkpoint?.invoke()
            val marks = batch.joinToString(",") { "?" }
            db.rawQuery("SELECT ch, gid, sh FROM chan WHERE ch IN ($marks)", batch.toTypedArray()).use { c ->
                while (c.moveToNext()) {
                    byShift.getOrPut(c.getLong(2)) { HashMap() }
                        .getOrPut(c.getLong(1)) { ArrayList(1) }.add(c.getString(0))
                }
            }
            batch.clear()
        }
        for (key in keys) {
            batch.add(key)
            if (batch.size == 400) readBatch()
        }
        if (batch.isNotEmpty()) readBatch()
        return byShift.map { (shift, byGid) -> Group(shift, byGid) }
    }

    /** Read just the mapped playlist keys so startup does not build the guide search groups. */
    fun mappedChannels(): Set<String> = readStableLinks(emptySet()) {
        buildSet { forEachLinkRow("ch") { add(it.getString(1)) } }
    }

    /** Check saved priority channels without scanning the guide's entire channel map. */
    fun mappedChannels(channels: List<String>): Set<String> =
        links(channels).mapTo(HashSet()) { it.ch }

    internal fun releaseReadCache() { allGroupsCache = null }

    @Volatile private var allGroupsCache: Pair<Long, java.lang.ref.SoftReference<List<Group>>>? = null

    /**
     * Listings in [fromMs, toMs), by channel, in time order.
     *  - [light]: just the parts the guide grid needs (title, times, episode, image), without
     *    descriptions and cast. Several times quicker to read and much smaller in memory;
     *    details are fetched for the show you're looking at ([program]).
     *  - [channels]: only these channels (the group on screen first, the rest afterwards).
     * Channels that share a guide channel (and time shift) get the very same list.
     */
    fun range(
        fromMs: Long,
        toMs: Long,
        onlyChannel: String? = null,
        light: Boolean = false,
        channels: Collection<String>? = null,
        checkpoint: (() -> Unit)? = null
    ): Map<String, List<EpgProgram>> {
        // A guide file swapped in while this was reading (channels moved to new guide channel
        // rows, the old listings being deleted): read again, so nothing comes back half there.
        repeat(2) {
            val at = changes
            val got = rangeOnce(fromMs, toMs, onlyChannel, light, channels, checkpoint)
            if (changes == at) return got
        }
        return rangeOnce(fromMs, toMs, onlyChannel, light, channels, checkpoint)
    }

    /** At most two rows per guide identity/shift, shared by every alias. */
    fun nowNext(
        atMs: Long,
        channels: Collection<String>? = null,
        reusableChannels: Collection<String> = emptyList(),
        reuse: Map<String, List<EpgProgram>> = emptyMap(),
        reuseRevision: Long = -1,
        checkpoint: (() -> Unit)? = null
    ): Map<String, List<EpgProgram>> {
        repeat(3) { attempt ->
            val revision = changes
            val known = if (revision == reuseRevision) reusableChannels.toHashSet() else emptySet()
            val out = HashMap<String, List<EpgProgram>>()
            val identities = ProgrammeIdentityPool()
            val wanted = if (channels == null) allGroups() else readStableLinks(emptyList()) {
                nowNextGroups(if (channels is Set<String>) channels else channels.toSet(), checkpoint)
            }
            wanted.forEach { group ->
                val unread = ArrayList<Long>()
                group.byGid.forEach { (gid, aliases) ->
                    val reused = aliases.firstOrNull { it in known }
                    if (reused == null) unread += gid
                    else reuse[reused]?.takeIf { it.isNotEmpty() }?.let { rows -> aliases.forEach { out[it] = rows } }
                }
                val from = atMs - group.shiftMs
                // Bounded compound queries avoid one JNI/CursorWindow round-trip per identity.
                // Nested ordered LIMIT works on API24 SQLite; no window functions are needed.
                for (firstIndex in unread.indices step 60) {
                    checkpoint?.invoke()
                    val part = unread.subList(firstIndex, minOf(firstIndex + 60, unread.size))
                    val query = part.joinToString(" UNION ALL ") {
                        "SELECT * FROM (SELECT $LIGHT_COLUMNS FROM listings WHERE gid = ? AND start >= ? AND stop > ? ORDER BY start LIMIT 2)"
                    }
                    val args = part.flatMap { listOf(it.toString(), (from - MAX_SHOW_MS - 3 * HOUR_MS).toString(), from.toString()) }.toTypedArray()
                    val lists = HashMap<Long, ArrayList<EpgProgram>>()
                    readableDatabase.rawQuery(query, args).use { c ->
                        while (c.moveToNext()) lists.getOrPut(c.getLong(0)) { ArrayList(2) } += lightProgram(c, group.shiftMs, identities)
                    }
                    for (gid in part) {
                        val first = lists[gid].orEmpty()
                        // Preserve Home's next = first start >= current.stop rule even for a
                        // provider archive containing overlapping rows.
                        val rows = if (first.size == 2 && first[1].startMs < first[0].stopMs) {
                            val next = readableDatabase.rawQuery(
                                "SELECT $LIGHT_COLUMNS FROM listings WHERE gid = ? AND start >= ? AND stop > ? ORDER BY start LIMIT 1",
                                arrayOf(gid.toString(), (first[0].stopMs - group.shiftMs).toString(), from.toString())
                            ).use { c -> if (c.moveToFirst()) lightProgram(c, group.shiftMs, identities) else null }
                            listOfNotNull(first[0], next)
                        } else first
                        if (rows.isNotEmpty()) group.byGid.getValue(gid).forEach { out[it] = rows }
                    }
                }
            }
            if (changes == revision || attempt == 2) return out
        }
        error("Unreachable")
    }

    /** The earliest-starting listing still on at [atMs]. Shared aliases get the same model. */
    internal fun currentProgramsAt(
        atMs: Long,
        channels: List<String>,
        checkpoint: (() -> Unit)? = null,
    ): Map<String, EpgProgram> {
        if (channels.isEmpty()) return emptyMap()
        val at = atMs.toString()
        val earliest = (atMs - MAX_SHOW_MS - 3 * HOUR_MS).toString()
        repeat(3) { attempt ->
            val revision = changes
            val out = HashMap<String, EpgProgram>()
            val identities = ProgrammeIdentityPool()
            val byShift = HashMap<Long, MutableMap<Long, EpgProgram>>()
            for (part in channels.chunked(300)) {
                checkpoint?.invoke()
                val placeholders = part.joinToString(",") { "?" }
                val query = """
                    SELECT $LIGHT_COLUMNS, ch, shift_ms, listing_id FROM (
                        SELECT p.*, c.ch, c.sh AS shift_ms, p.rowid AS listing_id
                        FROM chan c JOIN listings p ON p.rowid = (
                            SELECT l.rowid FROM listings l
                            WHERE l.gid = c.gid AND l.start >= ? - c.sh
                            AND l.start <= ? - c.sh AND l.stop > ? - c.sh
                            ORDER BY l.start LIMIT 1
                        )
                        WHERE c.ch IN ($placeholders)
                    )
                """.trimIndent()
                val args = arrayOf(earliest, at, at, *part.toTypedArray())
                readableDatabase.rawQuery(query, args).use { cursor ->
                    val channelColumn = cursor.getColumnIndexOrThrow("ch")
                    val shiftColumn = cursor.getColumnIndexOrThrow("shift_ms")
                    val listingColumn = cursor.getColumnIndexOrThrow("listing_id")
                    while (cursor.moveToNext()) {
                        val shift = cursor.getLong(shiftColumn)
                        val listings = byShift.getOrPut(shift) { HashMap() }
                        out[cursor.getString(channelColumn)] = listings.getOrPut(cursor.getLong(listingColumn)) {
                            lightProgram(cursor, shift, identities)
                        }
                    }
                }
            }
            if (changes == revision || attempt == 2) return out
        }
        error("Unreachable")
    }

    /**
     * Search keeps its complete six-hour semantics without retaining that window globally.
     * Check titles before constructing programme models; SQLite NOCASE would lose Unicode
     * matches compared with the UI's existing String.contains(ignoreCase = true).
     */
    fun titleMatches(
        fromMs: Long,
        toMs: Long,
        query: String,
        channels: Collection<String>,
        checkpoint: (() -> Unit)? = null
    ): Map<String, EpgProgram> {
        repeat(3) { attempt ->
            val revision = changes
            val out = HashMap<String, EpgProgram>()
            val identities = ProgrammeIdentityPool()
            for (group in groups(links(channels))) {
                val found = HashSet<Long>()
                val from = fromMs - group.shiftMs
                for (part in group.byGid.keys.chunked(GID_CHUNK)) {
                    checkpoint?.invoke()
                    readableDatabase.rawQuery(
                        "SELECT $LIGHT_COLUMNS FROM listings WHERE gid IN (${part.joinToString(",")}) AND start >= ? AND start < ? AND stop > ? ORDER BY gid, start",
                        arrayOf((from - MAX_SHOW_MS - 3 * HOUR_MS).toString(), (toMs - group.shiftMs).toString(), from.toString())
                    ).use { c ->
                        var read = 0
                        while (c.moveToNext()) {
                            if (read++ % 256 == 0) checkpoint?.invoke()
                            val gid = c.getLong(0)
                            if (gid in found || !c.getString(3).contains(query, ignoreCase = true)) continue
                            found += gid
                            val p = lightProgram(c, group.shiftMs, identities)
                            group.byGid[gid]?.forEach { out[it] = p }
                        }
                    }
                }
            }
            if (changes == revision || attempt == 2) return out
        }
        error("Unreachable")
    }

    /**
     * Every airing of a show whose title contains [query] between [fromMs] and [toMs], on
     * [channels], soonest first (at most [limit]): (channel key, show). A guide channel several
     * playlist channels share is listed once, under the first eligible one in [channels].
     */
    fun titleAirings(
        fromMs: Long,
        toMs: Long,
        query: String,
        channels: List<String>,
        limit: Int,
        checkpoint: (() -> Unit)? = null,
        eligible: (String, EpgProgram) -> Boolean = { _, _ -> true },
    ): List<Pair<String, EpgProgram>> {
        val order = HashMap<String, Int>(channels.size * 2)
        channels.forEachIndexed { i, k -> order.putIfAbsent(k, i) }
        val out = ArrayList<Pair<String, EpgProgram>>()
        val identities = ProgrammeIdentityPool()
        // LIKE narrows it down inside SQLite; contains() decides.
        val like = likePattern(query)
        for (group in groups(links(channels))) {
            val from = fromMs - group.shiftMs
            for (part in group.byGid.keys.chunked(GID_CHUNK)) {
                checkpoint?.invoke()
                readableDatabase.rawQuery(
                    "SELECT $LIGHT_COLUMNS FROM listings WHERE gid IN (${part.joinToString(",")}) AND start < ? AND stop > ? AND title LIKE ? ESCAPE '\\'",
                    arrayOf((toMs - group.shiftMs).toString(), from.toString(), like)
                ).use { c ->
                    var read = 0
                    while (c.moveToNext()) {
                        if (read++ % 256 == 0) checkpoint?.invoke()
                        if (!c.getString(3).contains(query, ignoreCase = true)) continue
                        // The first channel sharing this listing may have no replay, even if a sibling does.
                        val program = lightProgram(c, group.shiftMs, identities)
                        val key = group.byGid[c.getLong(0)]?.asSequence()?.filter { eligible(it, program) }
                            ?.minByOrNull { order[it] ?: Int.MAX_VALUE } ?: continue
                        out += key to program
                    }
                }
            }
        }
        out.sortWith(compareBy<Pair<String, EpgProgram>> { it.second.startMs }.thenBy { order[it.first] ?: Int.MAX_VALUE })
        return if (out.size > limit) out.subList(0, limit).toList() else out
    }

    private fun lightProgram(c: Cursor, shift: Long, identities: ProgrammeIdentityPool) = EpgProgram(
        startMs = c.getLong(1) + shift,
        stopMs = c.getLong(2) + shift,
        title = c.getString(3),
        episode = if (c.isNull(4)) null else XmltvParser.cleanEpisode(c.getString(4)),
        icon = if (c.isNull(5)) null else c.getString(5),
        providerProgramId = if (c.isNull(6)) null else c.getString(6),
        providerSourceIdentity = if (c.isNull(7)) null else identities.share(c.getString(7)),
        englishTitle = c.englishTitle(8),
        onlyNonEnglishTitles = c.getInt(9) != 0
    )

    // The empty string reuses the primary title (column 3) when it was explicitly tagged English.
    private fun Cursor.englishTitle(index: Int): String? = getString(index)?.ifEmpty { getString(3) }

    private fun rangeOnce(
        fromMs: Long,
        toMs: Long,
        onlyChannel: String?,
        light: Boolean,
        channels: Collection<String>?,
        checkpoint: (() -> Unit)?
    ): Map<String, List<EpgProgram>> {
        checkpoint?.invoke()
        val out = HashMap<String, List<EpgProgram>>()
        val providerIdentities = ProgrammeIdentityPool()
        val columns = if (light) LIGHT_COLUMNS else FULL_COLUMNS
        val wanted = when {
            onlyChannel != null -> groups(links(listOf(onlyChannel)))
            channels != null -> groups(links(channels))
            else -> allGroups()
        }
        for (group in wanted) {
            checkpoint?.invoke()
            val sh = group.shiftMs
            val lists = HashMap<Long, ArrayList<EpgProgram>>()
            // Read by start time: shows starting in the window, plus ones that started up to
            // [MAX_SHOW_MS] earlier and are still on.
            val timeArgs = arrayOf((fromMs - sh - MAX_SHOW_MS).toString(), (toMs - sh).toString(), (fromMs - sh).toString())
            group.byGid.keys.chunked(GID_CHUNK).forEach { part ->
                checkpoint?.invoke()
                val sql = "SELECT $columns FROM listings WHERE gid IN (${part.joinToString(",")}) AND start >= ? AND start < ? AND stop > ?"
                readableDatabase.rawQuery(sql, timeArgs).use { c ->
                    var rows = 0
                    while (c.moveToNext()) {
                        if (rows++ % 256 == 0) checkpoint?.invoke()
                        val p = if (light) lightProgram(c, sh, providerIdentities) else EpgProgram(
                            startMs = c.getLong(1) + sh,
                            stopMs = c.getLong(2) + sh,
                            title = c.getString(3),
                            description = if (c.isNull(4)) null else c.getString(4),
                            category = if (c.isNull(5)) null else c.getString(5),
                            episode = if (c.isNull(6)) null else XmltvParser.cleanEpisode(c.getString(6)),
                            icon = if (c.isNull(7)) null else c.getString(7),
                            year = if (c.isNull(8)) null else c.getInt(8),
                            people = if (c.isNull(9)) emptyList() else c.getString(9).split('\u001F'),
                            providerProgramId = if (c.isNull(10)) null else c.getString(10),
                            providerSourceIdentity = if (c.isNull(11)) null else providerIdentities.share(c.getString(11)),
                            englishTitle = c.englishTitle(12),
                            onlyNonEnglishTitles = c.getInt(13) != 0
                        )
                        lists.getOrPut(c.getLong(0)) { ArrayList() } += p
                    }
                }
            }
            lists.forEach { (gid, list) ->
                checkpoint?.invoke()
                list.sortBy { it.startMs }
                list.trimToSize()
                group.byGid[gid]?.forEach { ch -> out[ch] = list }
            }
        }
        return out
    }

    /**
     * Sports: every listing starting in [fromMs, toMs) and still on after [minStopMs], one at a
     * time, read in a single pass (the caller picks out what it wants as the rows go by). A show
     * on a guide channel several playlist channels use is handed over once for each of them.
     */
    fun scanListings(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?) -> Unit
    ) = scanListingsGrouped(fromMs, toMs, minStopMs) { channels, start, stop, title, descr, cat ->
        for (ch in channels) onRow(ch, start, stop, title, descr, cat)
    }

    /** A guide show is read once even when many playlist channels share it. */
    fun scanListingsGrouped(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        onRow: (channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?) -> Unit
    ) = scanListingsGrouped(fromMs, toMs, minStopMs) { channels, start, stop, text ->
        onRow(channels, start, stop, text.title(), text.description(), text.category())
    }

    /**
     * The same read, with each show's text left in [ListingText] for the caller to look at: most shows in a
     * big guide are looked at once and dropped, and making strings of them all was most of the garbage.
     *
     * Android hands rows over 2 MB at a time, and for every further 2 MB runs the query again from its first
     * row. So each query asks for few enough guide channels to fit (three days of [SCAN_GIDS] of them is
     * about 1 MB) and is always the same statement, which SQLite then only has to work out once.
     */
    fun scanListingsGrouped(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        onRow: (channels: List<String>, start: Long, stop: Long, text: ListingText) -> Unit
    ) {
        val sql = "SELECT gid, start, stop, title, descr, cat FROM listings WHERE gid IN (${List(SCAN_GIDS) { "?" }.joinToString(",")}) " +
            "AND start >= ? AND start < ? AND stop > ?"
        val text = ListingText()
        for (group in allGroups()) {
            val sh = group.shiftMs
            // In the order the listings are stored, so the file is read from front to back.
            val gids = group.byGid.keys.toLongArray().apply { sort() }
            for (first in gids.indices step SCAN_GIDS) {
                // (The last few are filled up with a repeat, which finds nothing twice.)
                val args = Array(SCAN_GIDS + 3) { i ->
                    when (i) {
                        SCAN_GIDS -> fromMs - sh
                        SCAN_GIDS + 1 -> toMs - sh
                        SCAN_GIDS + 2 -> minStopMs - sh
                        else -> gids[minOf(first + i, gids.lastIndex)]
                    }.toString()
                }
                readableDatabase.rawQuery(sql, args).use { c ->
                    // Going forward only: no need to keep the rows before the one asked for in each refill.
                    if (android.os.Build.VERSION.SDK_INT >= 28) (c as? android.database.sqlite.SQLiteCursor)?.setFillWindowForwardOnly(true)
                    var gid = -1L
                    var channels: List<String>? = null
                    while (c.moveToNext()) {
                        val at = c.getLong(0)
                        if (at != gid) {
                            gid = at
                            channels = group.byGid[at]
                        }
                        text.read(c, 3)
                        onRow(channels ?: continue, c.getLong(1) + sh, c.getLong(2) + sh, text)
                    }
                }
            }
        }
    }

    /** Stream provider titles and a show-details flag, without retrieving descriptions. */
    internal fun scanCoverage(
        fromMs: Long,
        toMs: Long,
        checkpoint: () -> Unit,
        onRow: (channels: List<String>, title: String, hasShowDetails: Boolean) -> Unit
    ) {
        for (group in allGroups()) {
            val shift = group.shiftMs
            val args = arrayOf((toMs - shift).toString(), (fromMs - shift).toString())
            group.byGid.keys.chunked(GID_CHUNK).forEach { part ->
                checkpoint()
                val sql = """SELECT gid, title,
                    (COALESCE(TRIM(descr), '') COLLATE NOCASE NOT IN ('', TRIM(title)) OR COALESCE(TRIM(ep), '') <> '')
                    FROM listings WHERE gid IN (${part.joinToString(",")})
                    AND start < ? AND stop > ? AND stop > start"""
                readableDatabase.rawQuery(sql, args).use { c ->
                    while (c.moveToNext()) {
                        if (c.position % 128 == 0) checkpoint()
                        val keys = group.byGid[c.getLong(0)] ?: continue
                        onRow(keys, c.getString(1), c.getInt(2) != 0)
                    }
                }
            }
        }
    }

    /**
     * Sports: listings starting in [fromMs, toMs) and still on at [minStopMs] whose title (or, with
     * [inDescription], description) contains any of [words], ignoring case. Channel key -> show.
     * Asked in parts so a busy day's team names never go over SQLite's limit on placeholders.
     */
    fun findByWords(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        words: Collection<String>,
        inDescription: Boolean = true,
        limit: Int = 4_000
    ): List<Pair<String, EpgProgram>> {
        val clean = words.map { it.trim() }.filter { it.length >= 3 }.distinct()
        if (clean.isEmpty()) return emptyList()
        // Read again if a guide file was swapped in meanwhile (see [range]).
        repeat(2) {
            val at = changes
            val got = findByWordsOnce(fromMs, toMs, minStopMs, clean, inDescription, limit)
            if (changes == at) return got
        }
        return findByWordsOnce(fromMs, toMs, minStopMs, clean, inDescription, limit)
    }

    /**
     * [text] anywhere in a value, as a LIKE pattern. SQLite only ignores case for A-Z ("é" doesn't
     * find "É"), so every other character matches anything here and the caller checks the value.
     */
    private fun likePattern(text: String): String = buildString {
        append('%')
        var i = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            when {
                c >= 128 -> append('_')
                c == '\\'.code || c == '%'.code || c == '_'.code -> append('\\').append(c.toChar())
                else -> append(c.toChar())
            }
            i += Character.charCount(c)
        }
        append('%')
    }

    private fun findByWordsOnce(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        clean: List<String>,
        inDescription: Boolean,
        limit: Int
    ): List<Pair<String, EpgProgram>> {
        val out = ArrayList<Pair<String, EpgProgram>>()
        val seen = HashSet<String>()
        val all = allGroups()
        clean.chunked(if (inDescription) 180 else 360).forEach { part ->
            val conds = part.flatMap { w ->
                if (inDescription) listOf("title LIKE ? ESCAPE '\\'", "descr LIKE ? ESCAPE '\\'") else listOf("title LIKE ? ESCAPE '\\'")
            }.joinToString(" OR ")
            val wordArgs = part.flatMap { w -> if (inDescription) listOf(likePattern(w), likePattern(w)) else listOf(likePattern(w)) }
            // LIKE alone settles plain words; the others are looked at again below.
            val check = part.any { w -> w.any { it.code >= 128 } }
            for (group in all) {
                val sh = group.shiftMs
                val args = (listOf((fromMs - sh).toString(), (toMs - sh).toString(), (minStopMs - sh).toString()) + wordArgs).toTypedArray()
                for (gids in group.byGid.keys.chunked(GID_CHUNK)) {
                    if (out.size >= limit) return out
                    val sql = "SELECT gid, start, stop, title, descr, cat FROM listings WHERE gid IN (${gids.joinToString(",")}) " +
                        "AND start >= ? AND start < ? AND stop > ? AND ($conds)"
                    readableDatabase.rawQuery(sql, args).use { c ->
                        while (c.moveToNext() && out.size < limit) {
                            val chans = group.byGid[c.getLong(0)] ?: continue
                            if (check && part.none { w ->
                                    c.getString(3).contains(w, ignoreCase = true) ||
                                        (inDescription && !c.isNull(4) && c.getString(4).contains(w, ignoreCase = true))
                                }) continue
                            val start = c.getLong(1) + sh
                            var program: EpgProgram? = null
                            for (ch in chans) {
                                if (out.size >= limit) break
                                if (!seen.add("$ch|$start")) continue
                                val p = program ?: EpgProgram(
                                    startMs = start,
                                    stopMs = c.getLong(2) + sh,
                                    title = c.getString(3),
                                    description = if (c.isNull(4)) null else c.getString(4),
                                    category = if (c.isNull(5)) null else c.getString(5)
                                ).also { program = it }
                                out += ch to p
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    /** One show's full details (description, cast…), for the show you're looking at. */
    fun program(ch: String, startMs: Long): EpgProgram? =
        range(startMs, startMs + 1, onlyChannel = ch)[ch]?.firstOrNull { it.startMs == startMs }

    /** One channel's listings across [fromMs, toMs) (overlay mode's full schedule, catch-up). */
    fun channelRange(ch: String, fromMs: Long, toMs: Long): List<EpgProgram> =
        range(fromMs, toMs, ch)[ch].orEmpty()

    /** Archive extensions compare against the complete stored guide, not a UI cache window. */
    fun channelEnd(ch: String): Long? = readableDatabase.rawQuery(
        "SELECT MAX(l.stop + c.sh) FROM chan c JOIN listings l ON l.gid = c.gid WHERE c.ch = ?", arrayOf(ch)
    ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    fun autoMatches(): Map<String, EpgAssignment> {
        val out = HashMap<String, EpgAssignment>()
        readableDatabase.rawQuery("SELECT ch, source, xmltv FROM auto", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = EpgAssignment(c.getString(1), c.getString(2))
        }
        return out
    }

    // ------------------------------------------------------------ guide files as they're read
    //
    // A guide file's listings (for the guide channels a playlist channel could use) are written
    // here while the file is read, a guide channel at a time, instead of being held in memory.
    // They're written under new guide channel rows nobody points at yet, so the guide on screen
    // stays as it was until the whole file is in; then the playlist channels are moved over to
    // the new rows in one short step and the old listings are deleted a batch at a time.

    /**
     * What's known about one guide channel: how many listings it had, how far ahead they go and
     * how many are placeholders ("Programming"…). [hasRows] false: the listings themselves aren't
     * kept (no playlist channel uses this guide channel), only these numbers.
     */
    class StagedMeta(val count: Int, val lastStop: Long, val placeholders: Int, val hasRows: Boolean = true)

    /**
     * A guide file as it was last read: its stamp, when, the guide channels kept from it, and
     * how many channels it [listed] before its first show (those were matched by their names and
     * ids; 0: none, so its shows were matched by their channel ids alone).
     */
    class SourceState(val stamp: String, val made: Long, val meta: Map<String, StagedMeta>, val listed: Int)

    /**
     * One guide file being read in: [add] each guide channel's shows, then [finish] (or [abort]).
     * [only]: see [startSource].
     */
    inner class SourceWriter internal constructor(
        private val src: String,
        private val only: Set<String>? = null,
        private val hurry: () -> Boolean = { false }
    ) {
        private val db = writableDatabase
        private var fullStatement: android.database.sqlite.SQLiteStatement? = null
        private var tailStatement: android.database.sqlite.SQLiteStatement? = null
        private var tailSize = 0
        // Pack a fixed-size INSERT across guide channels without allocating a wrapper per listing.
        private val pendingGids = LongArray(SOURCE_INSERT_ROWS)
        private val pendingPrograms = arrayOfNulls<EpgProgram>(SOURCE_INSERT_ROWS)
        private var pendingSize = 0
        private var rows = 0
        private val gids = HashMap<String, Long>()
        private val meta = HashMap<String, LongArray>() // count, lastStop, placeholders
        private val countedOnly = HashSet<String>()
        /** Guide channels the file listed in more than one part (see [oneSchedule]). */
        private val repeated = HashSet<String>()
        private var open = true
        /** [finish] went all the way through: nothing left for [abort] to clear. */
        private var stored = false

        init {
            // A read that never finished (the app was closed part-way): what it left goes first.
            markUnfinishedDead(db, src)
            // A few channels more take little room: what's waiting to be deleted can wait on.
            if (only == null) purgeDead(hurry)
            db.beginTransaction()
        }

        private fun statement(size: Int): android.database.sqlite.SQLiteStatement {
            check(open) { "Source writer is closed" }
            fun compile() = db.compileStatement(
                "INSERT INTO listings ($FULL_COLUMNS) VALUES " + List(size) { LISTING_VALUES }.joinToString(",")
            )
            if (size == SOURCE_INSERT_ROWS) return fullStatement ?: compile().also { fullStatement = it }
            if (tailSize != size) {
                tailStatement?.close()
                tailStatement = null
                tailSize = size
            }
            return tailStatement ?: compile().also { tailStatement = it }
        }

        private fun closeStatements() {
            runCatching { fullStatement?.close() }; fullStatement = null
            runCatching { tailStatement?.close() }; tailStatement = null
        }

        private fun flushListings() {
            if (pendingSize == 0) return
            val stmt = statement(pendingSize)
            try {
                for (index in 0 until pendingSize) {
                    bindListingValues(stmt, index * LISTING_COLUMNS, pendingGids[index], checkNotNull(pendingPrograms[index]), 0L)
                }
                stmt.executeInsert()
            } finally {
                stmt.clearBindings()
            }
            clearPendingListings()
        }

        private fun clearPendingListings() {
            pendingPrograms.fill(null, toIndex = pendingSize)
            pendingSize = 0
        }

        private fun gidFor(xid: String): Long = gids.getOrPut(xid) {
            db.insertOrThrow("guide_ch", null, ContentValues().apply { put("src", src); put("xid", xid); put("state", PENDING) })
        }

        /**
         * [keepRows] false: the shows are only counted (how many, how far ahead, how many
         * placeholders), not stored. For a guide channel no playlist channel used last time: it
         * can still be compared with other guides, without its listings being written and then
         * deleted again at every update.
         */
        /** How many shows this read has stored so far, and when the last of them ends. */
        fun progress(): Pair<Long, Long> {
            var count = 0L
            var lastStop = 0L
            meta.forEach { (xid, m) ->
                if (xid in countedOnly) return@forEach // only counted, not stored
                count += m[0]; if (m[1] > lastStop) lastStop = m[1]
            }
            return count to lastStop
        }

        /** How many shows this read has found for guide channel [xid], stored or only counted. */
        fun found(xid: String): Long = meta[xid]?.get(0) ?: 0L

        fun add(xid: String, programs: List<EpgProgram>, isPlaceholder: (String) -> Boolean, keepRows: Boolean = true) {
            if (programs.isEmpty() || (only != null && xid !in only)) return
            check(open) { "Guide source is closed" }
            if (keepRows && meta[xid]?.let { it[0] > 0 } == true) repeated += xid
            val gid = gidFor(xid)
            val m = meta.getOrPut(xid) { LongArray(3) }
            if (!keepRows) countedOnly += xid
            // Counted as the file gives them (picking between guides goes by these), empty
            // entries included; but those aren't stored: the guide shows a gap the same way.
            for (p in programs) {
                m[0]++
                if (p.stopMs > m[1]) m[1] = p.stopMs
                if (isPlaceholder(p.title)) m[2]++
                if (keepRows && !isEmptyListing(p)) {
                    pendingGids[pendingSize] = gid
                    pendingPrograms[pendingSize++] = p
                    if (pendingSize == SOURCE_INSERT_ROWS) flushListings()
                }
            }
            if (!keepRows) return
            rows += programs.size
            // Written in parts, so the database's pending changes stay small on big guides.
            if (rows >= 50_000) {
                flushListings()
                rows = 0
                db.setTransactionSuccessful(); db.endTransaction(); db.beginTransaction()
            }
        }

        /**
         * The file is in: the playlist channels using this guide move over to the new listings,
         * and the file's stamp and channel list are stored. [kept]: every guide channel this
         * read was meant to keep, with or without listings in the hours kept (so next time it's
         * clear they were looked for). [listed]: see [SourceState]. [extraIds]: channel ids its
         * shows mention that aren't in its channel list. Returns what was read for each guide
         * channel. With [only], the stamp and the channel lists given here aren't used.
         */
        fun finish(
            stamp: String,
            channels: List<Triple<String, List<String>, String?>>,
            kept: Collection<String>,
            listed: Int = channels.size,
            extraIds: Collection<String> = emptyList(),
            /** Start of the hours kept ("Past Shows Kept"): shows from before still in it are carried over. 0: none. */
            keepFrom: Long = 0L,
            /** How much further this guide's shows are moved now than when they were stored (its time shift was changed), in ms. */
            movedBy: Long = 0L,
            isPlaceholder: (String) -> Boolean = { false }
        ): Map<String, StagedMeta> {
            flushListings()
            kept.forEach { gidFor(it) }
            if (repeated.isNotEmpty()) runCatching { oneSchedule() }
                .onFailure { if (it is android.database.sqlite.SQLiteFullException) throw it }
            val upd = db.compileStatement("UPDATE guide_ch SET cnt = ?, last_stop = ?, placeholders = ? WHERE gid = ?")
            meta.forEach { (xid, m) ->
                upd.clearBindings()
                upd.bindLong(1, m[0]); upd.bindLong(2, m[1]); upd.bindLong(3, m[2]); upd.bindLong(4, gids.getValue(xid))
                upd.executeUpdateDelete()
            }
            upd.close()
            changes++
            var ok = false
            try {
                val previousStarts = linkedSourceStarts(db, src)
                // The guide channels this file had before: channels pointing at them now point at
                // the new ones (or at nothing, when the file no longer has that guide channel).
                val old = ArrayList<Pair<Long, String>>()
                db.rawQuery("SELECT gid, xid FROM guide_ch WHERE src = ? AND state IN ($LIVE, $EMPTIED)", arrayOf(src)).use { c ->
                    while (c.moveToNext()) if (only == null || c.getString(1) in only) old += c.getLong(0) to c.getString(1)
                }
                // Shows that already aired and the new file no longer has (many guides start at
                // "now", or put "No information" over yesterday): kept, so the guide and catch-up
                // still show them for as long as Past Shows Kept says.
                if (keepFrom > 0L) runCatching { carryPastShows(old, keepFrom, System.currentTimeMillis(), movedBy, isPlaceholder) }
                    .onFailure { if (it is android.database.sqlite.SQLiteFullException) throw it }
                val move = db.compileStatement("UPDATE chan SET gid = ? WHERE gid = ?")
                val drop = db.compileStatement("DELETE FROM chan WHERE gid = ?")
                old.forEach { (oldGid, xid) ->
                    val now = gids[xid]
                    if (now != null) { move.clearBindings(); move.bindLong(1, now); move.bindLong(2, oldGid); move.executeUpdateDelete() }
                    else { drop.clearBindings(); drop.bindLong(1, oldGid); drop.executeUpdateDelete() }
                }
                move.close(); drop.close()
                if (only == null) db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE src = ? AND state IN ($LIVE, $EMPTIED)", arrayOf<Any>(src))
                else old.chunked(500).forEach { part ->
                    db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE gid IN (${part.joinToString(",") { it.first.toString() }})")
                }
                db.execSQL("UPDATE guide_ch SET state = $LIVE WHERE src = ? AND state = $PENDING", arrayOf<Any>(src))
                countedOnly.forEach { xid ->
                    db.execSQL("UPDATE guide_ch SET state = $EMPTIED WHERE gid = ?", arrayOf<Any>(gids.getValue(xid)))
                }
                if (only == null) saveSourceInfo(stamp, channels, listed, extraIds)
                putRevision(db, listOfNotNull(previousStarts, linkedSourceStarts(db, src)))
                db.setTransactionSuccessful()
                ok = true
            } finally {
                open = false
                try { db.endTransaction() } finally { changes++ }
            }
            // Only once the save really went through (it can still fail here when storage is full).
            stored = ok
            closeStatements()
            // The listings this file had before are left for [clearUpSoon], or for the next guide
            // read: the new guide doesn't have to wait for them to be deleted.
            return gids.keys.associateWith { xid ->
                val m = meta[xid]
                StagedMeta(m?.get(0)?.toInt() ?: 0, m?.get(1) ?: 0L, m?.get(2)?.toInt() ?: 0, hasRows = xid !in countedOnly)
            }
        }

        /** The file's stamp and channel list, for [finish]. */
        private fun saveSourceInfo(stamp: String, channels: List<Triple<String, List<String>, String?>>, listed: Int, extraIds: Collection<String>) {
            db.delete("guide_src_channels", "src = ?", arrayOf(src))
            val ch = db.compileStatement("INSERT INTO guide_src_channels (src, xid, names, icon) VALUES (?,?,?,?)")
            channels.forEach { (id, names, icon) ->
                ch.clearBindings()
                ch.bindString(1, src); ch.bindString(2, id)
                if (names.isEmpty()) ch.bindNull(3) else ch.bindString(3, names.joinToString("\u001F"))
                icon?.let { ch.bindString(4, it) } ?: ch.bindNull(4)
                ch.executeInsert()
            }
            ch.close()
            if (extraIds.isNotEmpty()) {
                val ex = db.compileStatement("INSERT INTO guide_src_channels (src, xid, extra) VALUES (?,?,1)")
                extraIds.forEach { id -> ex.clearBindings(); ex.bindString(1, src); ex.bindString(2, id); ex.executeInsert() }
                ex.close()
            }
            db.insertWithOnConflict("guide_src", null, ContentValues().apply {
                put("src", src); put("stamp", stamp); put("made", System.currentTimeMillis()); put("listed", listed)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }

        /**
         * Some guide files list a channel several times over, further down the file: the same
         * schedule again, a copy an hour early, another source's titles. Each part was tidied on
         * its own, so they ended up on top of each other (two shows on at once, and each screen
         * picking its own). Here each such channel is left with one schedule: times the file
         * gives most often win, then the part listed first; a show running into the next by up
         * to 5 minutes still counts as following it. Only these channels are looked at again.
         */
        private fun oneSchedule() {
            val drop = db.compileStatement("DELETE FROM listings WHERE rowid = ?")
            var fixed = 0
            try {
                for (xid in repeated) {
                    val gid = gids[xid] ?: continue
                    // start, stop -> how often listed, first rowid; every rowid in order.
                    class Slot(val start: Long, val stop: Long, val first: Long) { var listed = 0; val rows = ArrayList<Long>(2) }
                    val slots = LinkedHashMap<Pair<Long, Long>, Slot>()
                    db.rawQuery("SELECT rowid, start, stop FROM listings WHERE gid = ? ORDER BY rowid", arrayOf(gid.toString())).use { c ->
                        while (c.moveToNext()) {
                            val start = c.getLong(1); val stop = c.getLong(2)
                            val slot = slots.getOrPut(start to stop) { Slot(start, stop, c.getLong(0)) }
                            slot.listed++; slot.rows += c.getLong(0)
                        }
                    }
                    val kept = java.util.TreeMap<Long, Long>() // start -> stop
                    var changed = false
                    for (slot in slots.values.sortedWith(compareByDescending<Slot> { it.listed }.thenBy { it.first })) {
                        val soft = minOf(5 * 60_000L, (slot.stop - slot.start) / 2)
                        val prev = kept.floorEntry(slot.start)
                        val next = kept.ceilingEntry(slot.start)
                        val clash = (prev != null && prev.value - minOf(5 * 60_000L, (prev.value - prev.key) / 2) > slot.start) ||
                            (next != null && next.key < slot.stop - soft) ||
                            kept.subMap(slot.start, false, slot.stop - soft, false).isNotEmpty()
                        val extra = if (clash) slot.rows else slot.rows.drop(1)
                        if (!clash) kept[slot.start] = slot.stop
                        extra.forEach { id -> drop.clearBindings(); drop.bindLong(1, id); drop.executeUpdateDelete(); changed = true }
                    }
                    if (changed) fixed++
                }
            } finally {
                runCatching { drop.close() }
            }
            if (fixed > 0) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide: $fixed channels listed more than once in the file now have one schedule")
        }

        /**
         * For each guide channel the file had before and still has: the shows from before that
         * ended between [from] and [until] go to the new listings wherever the new file has no
         * real show at that time (a placeholder there gives way, unless it runs on past [until]).
         * [movedBy]: added to their times, see [finish].
         * Inside the read's transaction, a few hundred guide channels at a time.
         */
        private fun carryPastShows(old: List<Pair<Long, String>>, from: Long, until: Long, movedBy: Long, isPlaceholder: (String) -> Boolean) {
            val pairs = old.mapNotNull { (oldGid, xid) ->
                val now = gids[xid]
                if (now == null || xid in countedOnly) null else oldGid to now
            }
            if (pairs.isEmpty()) return
            // Moved, not copied: the old guide channels are thrown away right after (in the same
            // transaction), so there's no need to write each show a second time.
            val copy = db.compileStatement("UPDATE listings SET gid = ?, start = start + ?, stop = stop + ? WHERE rowid = ?")
            val drop = db.compileStatement("DELETE FROM listings WHERE rowid = ?")
            try {
                for (part in pairs.chunked(200)) {
                    val newOf = HashMap<Long, Long>(part.size * 2)
                    part.forEach { (o, n) -> newOf[o] = n }
                    // The new file's shows in those hours: rowid, start, stop, 1 = placeholder.
                    val fresh = HashMap<Long, ArrayList<LongArray>>()
                    db.rawQuery(
                        "SELECT gid, rowid, start, stop, title FROM listings WHERE gid IN (${part.joinToString(",") { it.second.toString() }}) AND start < ? AND stop > ?",
                        arrayOf(until.toString(), from.toString())
                    ).use { c ->
                        while (c.moveToNext()) {
                            fresh.getOrPut(c.getLong(0)) { ArrayList() } +=
                                longArrayOf(c.getLong(1), c.getLong(2), c.getLong(3), if (isPlaceholder(c.getString(4))) 1L else 0L)
                        }
                    }
                    // Moved once the read is done (a cursor reads in windows, and rows moving out from
                    // under it would make it skip some).
                    val moves = ArrayList<LongArray>()
                    db.rawQuery(
                        "SELECT gid, rowid, start, stop, title FROM listings WHERE gid IN (${part.joinToString(",") { it.first.toString() }}) AND stop > ? AND stop <= ? ORDER BY gid, start",
                        arrayOf((from - movedBy).toString(), (until - movedBy).toString())
                    ).use { c ->
                        while (c.moveToNext()) {
                            if (isPlaceholder(c.getString(4))) continue
                            val newGid = newOf[c.getLong(0)] ?: continue
                            val start = c.getLong(2) + movedBy; val stop = c.getLong(3) + movedBy
                            val rows = fresh.getOrPut(newGid) { ArrayList() }
                            // A real show then, or a placeholder still running after now: the new file wins.
                            if (rows.any { it[1] < stop && it[2] > start && (it[3] == 0L || it[2] > until) }) continue
                            rows.removeAll { r ->
                                val gone = r[3] == 1L && r[1] < stop && r[2] > start
                                if (gone && r[0] > 0L) { drop.clearBindings(); drop.bindLong(1, r[0]); drop.executeUpdateDelete() }
                                gone
                            }
                            moves += longArrayOf(newGid, c.getLong(1))
                            rows += longArrayOf(0L, start, stop, 0L)
                        }
                    }
                    for (m in moves) { copy.clearBindings(); copy.bindLong(1, m[0]); copy.bindLong(2, movedBy); copy.bindLong(3, movedBy); copy.bindLong(4, m[1]); copy.executeUpdateDelete() }
                }
            } finally {
                runCatching { copy.close() }; runCatching { drop.close() }
            }
        }

        /** Something went wrong: what this read wrote is dropped, and the guide stays as it was. */
        fun abort() {
            // Also after a [finish] that failed part-way (storage full): its new rows were left
            // waiting to be deleted until the next update, taking up the space that ran out.
            if (stored) return
            clearPendingListings()
            val wasOpen = open
            open = false
            if (wasOpen) runCatching { db.endTransaction() }
            closeStatements()
            runCatching { markUnfinishedDead(db, src); purgeDead(hurry) }
        }
    }

    /**
     * [only]: store just these guide channels, from the same file [src] was last read from. The
     * rest of what's stored from it (other guide channels, its stamp, its channel list) stays.
     *
     * [hurry]: see [purgeDead]; asked again between batches.
     */
    fun startSource(src: String, only: Set<String>? = null, hurry: () -> Boolean = { false }): SourceWriter =
        SourceWriter(src, only, hurry)

    /** Guide channel rows a read of [src] wrote but never finished: marked for deleting. */
    private fun markUnfinishedDead(db: SQLiteDatabase, src: String) {
        db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE src = ? AND state = $PENDING", arrayOf<Any>(src))
    }

    /** A guide file as it was last read in, or null when it never was (or its read never finished). */
    fun sourceState(src: String): SourceState? {
        val info = readableDatabase.rawQuery("SELECT stamp, made, listed FROM guide_src WHERE src = ?", arrayOf(src)).use { c ->
            if (c.moveToFirst()) Triple(c.getString(0), c.getLong(1), c.getInt(2)) else null
        } ?: return null
        val meta = HashMap<String, StagedMeta>()
        readableDatabase.rawQuery(
            "SELECT xid, cnt, last_stop, placeholders, state FROM guide_ch WHERE src = ? AND state IN ($LIVE, $EMPTIED)", arrayOf(src)
        ).use { c ->
            while (c.moveToNext()) meta[c.getString(0)] = StagedMeta(c.getInt(1), c.getLong(2), c.getInt(3), hasRows = c.getInt(4) == LIVE)
        }
        return SourceState(info.first, info.second, meta, info.third)
    }

    /** Channel ids a read-in guide's shows mention that aren't in its channel list. */
    fun sourceExtraIds(src: String): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT xid FROM guide_src_channels WHERE src = ? AND extra = 1", arrayOf(src)).use { c ->
            while (c.moveToNext()) out += c.getString(0)
        }
        return out
    }

    /** A read-in guide's own channel list, in the file's order: id, display names, logo. */
    fun sourceChannels(src: String): List<Triple<String, List<String>, String?>> {
        val out = ArrayList<Triple<String, List<String>, String?>>()
        readableDatabase.rawQuery("SELECT xid, names, icon FROM guide_src_channels WHERE src = ? AND extra = 0 ORDER BY rowid", arrayOf(src)).use { c ->
            while (c.moveToNext()) out += Triple(
                c.getString(0),
                if (c.isNull(1)) emptyList() else c.getString(1).split('\u001F'),
                if (c.isNull(2)) null else c.getString(2)
            )
        }
        return out
    }

    // ------------------------------------------------------------ which guide each channel uses

    /** Every guide channel that can be pointed at, as "guide file + NUL + channel id" -> its row and whether its listings are kept. */
    private fun guideChannels(db: SQLiteDatabase): HashMap<String, Pair<Long, Boolean>> {
        val out = HashMap<String, Pair<Long, Boolean>>()
        db.rawQuery("SELECT gid, src, xid, state FROM guide_ch WHERE state IN ($LIVE, $EMPTIED)", null).use { c ->
            while (c.moveToNext()) out[c.getString(1) + "\u0000" + c.getString(2)] = c.getLong(0) to (c.getInt(3) == LIVE)
        }
        return out
    }

    /**
     * Guide channels nobody points at any more: their listings aren't kept (only what's known
     * about them, so they can still be compared with other guides). Inside the caller's
     * transaction; [emptyOut] deletes the listings afterwards.
     */
    private fun releaseUnused(db: SQLiteDatabase) {
        db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE state = $LIVE AND src = ? AND gid NOT IN (SELECT gid FROM chan)", arrayOf<Any>(OWN_SOURCE))
        db.execSQL("UPDATE guide_ch SET state = $EMPTIED WHERE state = $LIVE AND gid NOT IN (SELECT gid FROM chan)")
    }

    /**
     * The guide after an update: every playlist channel in [links] points at its guide channel
     * (the listings themselves are already here, see [SourceWriter]); channels not in it have no
     * guide. Guide files not in [sources] are forgotten. Nothing is copied.
     */
    fun applyGuide(
        fingerprint: String,
        links: Map<String, GuideLink>,
        auto: Map<String, EpgAssignment>,
        parts: String?,
        sources: Collection<String>
    ) {
        changes++
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val gone = HashSet<String>()
                db.rawQuery("SELECT src FROM guide_src", null).use { c -> while (c.moveToNext()) gone += c.getString(0) }
                db.rawQuery("SELECT DISTINCT src FROM guide_ch WHERE state IN ($LIVE, $EMPTIED)", null).use { c -> while (c.moveToNext()) gone += c.getString(0) }
                gone -= sources.toSet()
                gone -= OWN_SOURCE
                gone.forEach { src -> forgetSource(db, src) }
                val known = guideChannels(db)
                val linksChanged = try {
                    !sameGuideLinks(db, links, known)
                } catch (e: RuntimeException) {
                    // CursorWindowAllocationException was hidden from the public SDK before API 33.
                    if (e !is android.database.sqlite.SQLiteException &&
                        e.javaClass.name != "android.database.CursorWindowAllocationException") throw e
                    true
                }
                if (linksChanged) {
                    db.delete("chan", null, null)
                    db.compileStatement("INSERT OR REPLACE INTO chan (ch, gid, sh) VALUES (?,?,?)").use { ins ->
                        links.forEach { (ch, link) ->
                            val gid = known[link.sourceId + "\u0000" + link.xmltvId]?.first ?: return@forEach
                            ins.clearBindings(); ins.bindString(1, ch); ins.bindLong(2, gid); ins.bindLong(3, link.shiftMs)
                            ins.executeInsert()
                        }
                    }
                }
                db.delete("auto", null, null)
                putAuto(db, auto)
                releaseUnused(db)
                // SourceWriter has already revised any programmes it published. When the links
                // also stay the same, metadata alone doesn't invalidate cached Sports matches.
                putFingerprint(db, fingerprint, parts, listingsChanged = linksChanged || gone.isNotEmpty())
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            changes++
        }
        clearUpLater()
    }

    private fun sameGuideLinks(db: SQLiteDatabase, links: Map<String, GuideLink>, known: Map<String, Pair<Long, Boolean>>): Boolean =
        db.rawQuery("SELECT ch, gid, sh FROM chan ORDER BY rowid", null).use { cursor ->
            // Row order matters because grouped Sports reads preserve the order of channel aliases.
            for ((channel, link) in links) {
                val (gid, live) = known[link.sourceId + "\u0000" + link.xmltvId] ?: continue
                // An emptied guide can still have rows waiting for background cleanup.
                if (!live) return@use false
                if (!cursor.moveToNext() || cursor.getString(0) != channel || cursor.getLong(1) != gid ||
                    cursor.getLong(2) != link.shiftMs) return@use false
            }
            !cursor.moveToNext()
        }

    private fun putAuto(db: SQLiteDatabase, auto: Map<String, EpgAssignment>) {
        if (auto.isEmpty()) return
        val stmt = db.compileStatement("INSERT OR REPLACE INTO auto (ch, source, xmltv) VALUES (?,?,?)")
        auto.forEach { (ch, a) ->
            stmt.clearBindings(); stmt.bindString(1, ch); stmt.bindString(2, a.sourceId); stmt.bindString(3, a.xmltvId)
            stmt.executeInsert()
        }
        stmt.close()
    }

    /** A guide file that's no longer used: everything read from it goes (inside the caller's transaction). */
    private fun forgetSource(db: SQLiteDatabase, src: String) {
        db.execSQL("DELETE FROM chan WHERE gid IN (SELECT gid FROM guide_ch WHERE src = ?)", arrayOf<Any>(src))
        db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE src = ?", arrayOf<Any>(src))
        db.delete("guide_src", "src = ?", arrayOf(src))
        db.delete("guide_src_channels", "src = ?", arrayOf(src))
    }

    /**
     * Changes just these channels' guides (Assign EPG: unassigned, given another guide channel,
     * or back to automatic), drops their automatic matches, and stores the new fingerprint, in
     * one go. Channels in [channels] but not in [links] end up with no guide. [listings]: the
     * shows of guide channels that may not be stored yet ("guide file + NUL + channel id" ->
     * shows, in the guide's own times); ones already stored are left as they are.
     */
    fun setChannels(
        fingerprint: String,
        channels: Set<String>,
        links: Map<String, GuideLink>,
        listings: Map<String, List<EpgProgram>>,
        isPlaceholder: (String) -> Boolean,
        /** Automatic matches found for these channels (kept for next time). */
        auto: Map<String, EpgAssignment> = emptyMap(),
        parts: String? = null
    ) {
        changes++
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                channels.forEach { ch ->
                    db.delete("chan", "ch = ?", arrayOf(ch))
                    db.delete("auto", "ch = ?", arrayOf(ch))
                }
                val ins = db.compileStatement("INSERT OR REPLACE INTO chan (ch, gid, sh) VALUES (?,?,?)")
                links.forEach { (ch, link) ->
                    val gid = ensureGuideChannel(db, link.sourceId, link.xmltvId, listings[link.sourceId + "\u0000" + link.xmltvId], isPlaceholder)
                        ?: return@forEach
                    ins.clearBindings(); ins.bindString(1, ch); ins.bindLong(2, gid); ins.bindLong(3, link.shiftMs)
                    ins.executeInsert()
                }
                ins.close()
                putAuto(db, auto)
                releaseUnused(db)
                putFingerprint(db, fingerprint, parts)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            changes++
        }
        clearUpLater()
    }

    /**
     * The row of guide channel [xid] of guide file [src] with its listings stored: as it is when
     * they already are, otherwise filled from [programs] (null and not stored: no row, null).
     * Inside the caller's transaction.
     */
    private fun ensureGuideChannel(
        db: SQLiteDatabase,
        src: String,
        xid: String,
        programs: List<EpgProgram>?,
        isPlaceholder: (String) -> Boolean
    ): Long? {
        var gid: Long? = null
        var state = -1
        db.rawQuery("SELECT gid, state FROM guide_ch WHERE src = ? AND xid = ? AND state IN ($LIVE, $EMPTIED) LIMIT 1", arrayOf(src, xid)).use { c ->
            if (c.moveToFirst()) { gid = c.getLong(0); state = c.getInt(1) }
        }
        if (gid != null && state == LIVE) return gid
        if (programs == null) return null
        val id = gid ?: db.insertOrThrow("guide_ch", null, ContentValues().apply { put("src", src); put("xid", xid); put("state", LIVE) })
        // Emptied before: whatever a cleanup hadn't got to yet goes, so nothing is stored twice.
        db.delete("listings", "gid = ?", arrayOf(id.toString()))
        val stmt = db.compileStatement(
            "INSERT INTO listings ($FULL_COLUMNS) VALUES $LISTING_VALUES"
        )
        var lastStop = 0L
        var placeholders = 0L
        programs.forEach { p ->
            if (!isEmptyListing(p)) {
                bindListing(stmt, id, p, 0L)
                stmt.executeInsert()
            }
            if (p.stopMs > lastStop) lastStop = p.stopMs
            if (isPlaceholder(p.title)) placeholders++
        }
        stmt.close()
        db.execSQL(
            "UPDATE guide_ch SET cnt = ?, last_stop = ?, placeholders = ?, state = $LIVE WHERE gid = ?",
            arrayOf<Any>(programs.size.toLong(), lastStop, placeholders, id)
        )
        return id
    }

    /**
     * A playlist turned off or removed: its channels no longer point at a guide (every channel
     * key starts with its playlist's id and "|"), nor do [channels]; guide files in [sources]
     * went with it. Stores the new fingerprint, in one go. Nothing else in the guide changes, so
     * no guide has to be read again.
     */
    fun dropPlaylists(
        playlistIds: Collection<String>,
        channels: Collection<String>,
        fingerprint: String,
        parts: String,
        sources: Collection<String> = emptyList()
    ) {
        changes++
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                playlistIds.forEach { id ->
                    val prefix = "$id|"
                    val args = arrayOf(prefix.length.toString(), prefix)
                    db.delete("chan", "substr(ch, 1, ?) = ?", args)
                    db.delete("auto", "substr(ch, 1, ?) = ?", args)
                }
                channels.forEach { ch ->
                    db.delete("chan", "ch = ?", arrayOf(ch))
                    db.delete("auto", "ch = ?", arrayOf(ch))
                }
                sources.forEach { src -> forgetSource(db, src) }
                releaseUnused(db)
                putFingerprint(db, fingerprint, parts)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            changes++
        }
        clearUpLater()
    }

    /**
     * Adds a channel's listings for a time span (Xtream catch-up archive), replacing what's
     * stored for it at the times they cover. They go to the guide channel it points at (so channels sharing
     * that guide channel get them too); a channel with no guide gets a guide channel of its own.
     */
    fun putChannelRange(ch: String, fromMs: Long, toMs: Long, all: List<EpgProgram>) {
        // An empty entry from a catch-up list mustn't take a real show's place either.
        val programs = all.filterNot { isEmptyListing(it) }
        if (programs.isEmpty()) return
        changes++
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                var gid: Long? = null
                var sh = 0L
                db.rawQuery("SELECT gid, sh FROM chan WHERE ch = ?", arrayOf(ch)).use { c ->
                    if (c.moveToFirst()) { gid = c.getLong(0); sh = c.getLong(1) }
                }
                val id = gid ?: run {
                    var own: Long? = null
                    db.rawQuery("SELECT gid FROM guide_ch WHERE src = ? AND xid = ? AND state = $LIVE LIMIT 1", arrayOf(OWN_SOURCE, ch)).use { c ->
                        if (c.moveToFirst()) own = c.getLong(0)
                    }
                    val made = own ?: db.insertOrThrow("guide_ch", null, ContentValues().apply {
                        put("src", OWN_SOURCE); put("xid", ch); put("state", LIVE)
                    })
                    db.insertWithOnConflict("chan", null, ContentValues().apply { put("ch", ch); put("gid", made); put("sh", 0L) },
                        SQLiteDatabase.CONFLICT_REPLACE)
                    made
                }
                // Only what these shows cover is replaced: a catch-up list with gaps (some
                // providers leave hours out) keeps the shows already stored in between.
                db.compileStatement("DELETE FROM listings WHERE gid = ? AND start < ? AND stop > ?").use { remove ->
                    programs.forEach { p ->
                        remove.clearBindings()
                        remove.bindLong(1, id); remove.bindLong(2, p.stopMs - sh); remove.bindLong(3, p.startMs - sh)
                        remove.executeUpdateDelete()
                    }
                }
                val stmt = db.compileStatement(
                    "INSERT INTO listings ($FULL_COLUMNS) VALUES $LISTING_VALUES"
                )
                programs.forEach { p ->
                    bindListing(stmt, id, p, sh)
                    stmt.executeInsert()
                }
                stmt.close()
                putRevision(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            changes++
        }
    }

    /** These channels no longer have a guide (channels hidden in every profile). */
    fun deleteChannels(channels: Collection<String>) {
        changes++
        try {
            if (channels.isEmpty()) return
            val db = writableDatabase
            db.beginTransaction()
            try {
                channels.forEach { ch -> db.delete("chan", "ch = ?", arrayOf(ch)) }
                releaseUnused(db)
                putRevision(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            changes++
        }
        clearUpLater()
    }

    // ------------------------------------------------------------ clearing up

    /**
     * Deletes guide channel rows marked for deleting and their listings, a small batch at a time
     * with a short break after each, at low priority: on a slower box a big clear-up (an update
     * cut short by the app closing or updating) otherwise kept the processor busy at full speed
     * for a long while, right when the app was opening.
     *
     * While [hurry] says so (a guide update waiting on this, with nothing playing) a batch is
     * deleted at the caller's own priority, with no break after it.
     */
    private fun purgeDead(hurry: () -> Boolean = { false }) {
        val db = writableDatabase
        while (true) {
            val gids = ArrayList<Long>()
            db.rawQuery("SELECT gid FROM guide_ch WHERE state = $DEAD LIMIT $PURGE_BATCH", null).use { c -> while (c.moveToNext()) gids += c.getLong(0) }
            if (gids.isEmpty()) return
            if (hurry()) purgeBatch(db, gids)
            else gently {
                purgeBatch(db, gids)
                if (gids.size == PURGE_BATCH) Thread.sleep(PURGE_PAUSE_MS)
            }
        }
    }

    private fun purgeBatch(db: SQLiteDatabase, gids: List<Long>) {
        val list = gids.joinToString(",")
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM listings WHERE gid IN ($list)")
            db.execSQL("DELETE FROM guide_ch WHERE gid IN ($list)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Deletes the listings of guide channels nobody points at any more ([releaseUnused]), a batch at a time. */
    private fun emptyOut() {
        gently { emptyOutNow() }
    }

    private fun emptyOutNow() {
        val db = writableDatabase
        val gids = ArrayList<Long>()
        db.rawQuery(
            "SELECT gid FROM guide_ch WHERE state = $EMPTIED AND EXISTS (SELECT 1 FROM listings WHERE listings.gid = guide_ch.gid)", null
        ).use { c -> while (c.moveToNext()) gids += c.getLong(0) }
        gids.chunked(PURGE_BATCH).forEachIndexed { i, part ->
            if (i > 0) Thread.sleep(PURGE_PAUSE_MS)
            db.beginTransaction()
            try {
                // Asked again here: one of them may have been picked in Assign EPG, and its
                // listings stored, since the list above was made.
                db.execSQL("DELETE FROM listings WHERE gid IN (SELECT gid FROM guide_ch WHERE gid IN (${part.joinToString(",")}) AND state = $EMPTIED)")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    /** Runs [block] with this thread at low priority, then puts its priority back. */
    private inline fun gently(block: () -> Unit) {
        val tid = android.os.Process.myTid()
        val before = runCatching { android.os.Process.getThreadPriority(tid) }.getOrNull()
        if (before != null && before < android.os.Process.THREAD_PRIORITY_BACKGROUND) {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        }
        try {
            block()
        } finally {
            if (before != null && before < android.os.Process.THREAD_PRIORITY_BACKGROUND) {
                runCatching { android.os.Process.setThreadPriority(before) }
            }
        }
    }

    /** A clear-up is waiting to run or running, so asking again doesn't queue another. */
    private val clearUpQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    /** One low-priority thread of its own, so a clear-up never takes a thread guide updates need. */
    private val clearUpThread by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "nuvio-tidy").apply { isDaemon = true }
        }
    }

    /**
     * Clears up what's marked for deleting in the background, after a short wait, instead of
     * making whoever stored the guide wait for it (the new guide goes on screen first).
     */
    private fun clearUpLater() {
        if (!clearUpQueued.compareAndSet(false, true)) return
        runCatching {
            clearUpThread.execute {
                try {
                    Thread.sleep(CLEAR_UP_DELAY_MS)
                    clearUpQueued.set(false)
                    runCatching { purgeDead(); emptyOut() }
                } catch (_: InterruptedException) {
                    clearUpQueued.set(false)
                }
            }
        }.onFailure { clearUpQueued.set(false) }
    }

    /** A guide update is over: what its last read replaced is deleted in the background. */
    fun clearUpSoon() = clearUpLater()

    /** The clear-up [clearUpSoon] leaves for later, done now: when storage is short, and in tests. */
    internal fun clearUpNow() = purgeDead()

    /** How big the guide database is on storage. */
    internal fun fileBytes(): Long = runCatching { java.io.File(readableDatabase.path!!).length() }.getOrDefault(0L)

    /**
     * Finishes any clearing up an earlier run was interrupted in. Only the quick part (marking
     * what an abandoned read left) happens now; the deleting happens in the background.
     */
    fun tidy() {
        runCatching {
            // Only called when no guide file is being read in: anything still unfinished was abandoned.
            writableDatabase.execSQL("UPDATE guide_ch SET state = $DEAD WHERE state = $PENDING")
        }
        clearUpLater()
    }

    private fun bindListing(stmt: android.database.sqlite.SQLiteStatement, gid: Long, p: EpgProgram, shiftMs: Long) {
        stmt.clearBindings()
        bindListingValues(stmt, 0, gid, p, shiftMs)
    }

    private fun bindListingValues(stmt: android.database.sqlite.SQLiteStatement, offset: Int, gid: Long, p: EpgProgram, shiftMs: Long) {
        stmt.bindLong(offset + 1, gid)
        stmt.bindLong(offset + 2, p.startMs - shiftMs); stmt.bindLong(offset + 3, p.stopMs - shiftMs); stmt.bindString(offset + 4, p.title)
        p.description?.let { stmt.bindString(offset + 5, it) } ?: stmt.bindNull(offset + 5)
        p.category?.let { stmt.bindString(offset + 6, it) } ?: stmt.bindNull(offset + 6)
        p.episode?.let { stmt.bindString(offset + 7, it) } ?: stmt.bindNull(offset + 7)
        p.icon?.let { stmt.bindString(offset + 8, it) } ?: stmt.bindNull(offset + 8)
        p.year?.let { stmt.bindLong(offset + 9, it.toLong()) } ?: stmt.bindNull(offset + 9)
        if (p.people.isEmpty()) stmt.bindNull(offset + 10) else stmt.bindString(offset + 10, p.people.joinToString("\u001F"))
        p.providerProgramId?.let { stmt.bindString(offset + 11, it) } ?: stmt.bindNull(offset + 11)
        p.providerSourceIdentity?.let { stmt.bindString(offset + 12, it) } ?: stmt.bindNull(offset + 12)
        p.englishTitle?.let { stmt.bindString(offset + 13, if (it == p.title) "" else it) } ?: stmt.bindNull(offset + 13)
        stmt.bindLong(offset + 14, if (p.onlyNonEnglishTitles) 1L else 0L)
    }

    // ------------------------------------------------------------ sports shows
    //
    // The guide's shows that name a sport, a competition or a team (with their text
    // already cleaned up for matching), so Sports' channel search reads a few thousand rows instead
    // of the whole guide. Built by SportsMatcher from one read of the guide, and only good for the
    // guide [revision] it was built from. Its tables are made the first time they're used.

    /** What the sports-shows table holds: the guide it came from, the time span read, how many shows. */
    class SportsRowsInfo(
        val stamp: String, val rev: Long, val fromMs: Long, val toMs: Long, val rows: Int,
        val formatVersion: Int, val textBytes: Long, val wordCount: Int, val wordTextBytes: Long
    )

    private fun ensureSportsTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS sports_rows (
                ch TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
                descr TEXT, cat TEXT, nt TEXT NOT NULL, nd TEXT NOT NULL)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS sports_rows_start ON sports_rows(start)")
        db.execSQL("CREATE TABLE IF NOT EXISTS sports_words (w TEXT PRIMARY KEY)")
    }

    /** The sports-shows table's details, or null when there's none (never built, or being rebuilt). */
    fun sportsRowsInfo(): SportsRowsInfo? = runCatching {
        readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'sports_rows'", null).use { c ->
            if (!c.moveToFirst()) return@use null
            val stamp = c.getString(0) ?: return@use null
            val f = stamp.split('|')
            if (f.size < 4) null else SportsRowsInfo(stamp, f[0].toLong(), f[1].toLong(), f[2].toLong(), f[3].toInt(),
                f.getOrNull(5)?.toIntOrNull() ?: 0, f.getOrNull(6)?.toLongOrNull() ?: Long.MAX_VALUE,
                f.getOrNull(7)?.toIntOrNull() ?: Int.MAX_VALUE, f.getOrNull(8)?.toLongOrNull() ?: Long.MAX_VALUE)
        }
    }.getOrNull()

    /** The words the sports-shows table was built for (every show naming one of them is in it). */
    fun sportsRowsWords(): Set<String> = runCatching {
        val out = HashSet<String>()
        readableDatabase.rawQuery("SELECT w FROM sports_words", null).use { c -> while (c.moveToNext()) out += c.getString(0) }
        out
    }.getOrDefault(emptySet())

    /**
     * Rebuilds the sports-shows table: [add] each show, then [finish] (or [abort]). Shows are written
     * a couple of thousand at a time in short steps, so a guide update never waits long behind it.
     */
    inner class SportsRowsWriter internal constructor() {
        private val db = writableDatabase
        private val startedAt = changes
        private val buffer = ArrayList<Array<Any?>>(BATCH)
        private var bufferedTextBytes = 0L
        private var totalTextBytes = 0L
        private var open = true
        var rows = 0
            private set

        init {
            db.beginTransaction()
            try {
                ensureSportsTables(db)
                // Cleared first: a table that's half rebuilt is never taken for a finished one.
                db.delete("meta", "k = ?", arrayOf("sports_rows"))
                db.delete("sports_rows", null, null)
                db.delete("sports_words", null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        fun add(ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) {
            buffer += arrayOf(ch, start, stop, title, descr, cat, nt, nd)
            val textBytes = (ch.length.toLong() + title.length + (descr?.length ?: 0) +
                (cat?.length ?: 0) + nt.length + nd.length) * 2
            bufferedTextBytes += textBytes
            totalTextBytes += textBytes
            rows++
            if (buffer.size >= BATCH || bufferedTextBytes >= 2L * 1024 * 1024) {
                db.beginTransaction(); try { flush(); db.setTransactionSuccessful() } finally { db.endTransaction() }
            }
        }

        /** Writes what's waiting, inside the caller's transaction. */
        private fun flush() {
            if (buffer.isEmpty()) return
            val stmt = db.compileStatement("INSERT INTO sports_rows (ch, start, stop, title, descr, cat, nt, nd) VALUES (?,?,?,?,?,?,?,?)")
            for (r in buffer) {
                stmt.clearBindings()
                stmt.bindString(1, r[0] as String); stmt.bindLong(2, r[1] as Long); stmt.bindLong(3, r[2] as Long)
                stmt.bindString(4, r[3] as String)
                (r[4] as String?)?.let { stmt.bindString(5, it) } ?: stmt.bindNull(5)
                (r[5] as String?)?.let { stmt.bindString(6, it) } ?: stmt.bindNull(6)
                stmt.bindString(7, r[6] as String); stmt.bindString(8, r[7] as String)
                stmt.executeInsert()
            }
            stmt.close()
            buffer.clear()
            bufferedTextBytes = 0L
        }

        /** Marks the table finished for guide [rev] — unless the guide changed while it was read (then it's left unfinished, never used). */
        fun finish(rev: Long, fromMs: Long, toMs: Long, words: Collection<String>): Boolean {
            if (!open) return false
            open = false
            db.beginTransaction()
            try {
                flush()
                val ok = changes == startedAt
                if (ok) {
                    val w = db.compileStatement("INSERT OR IGNORE INTO sports_words (w) VALUES (?)")
                    words.forEach { w.clearBindings(); w.bindString(1, it); w.executeInsert() }
                    w.close()
                    db.insertWithOnConflict("meta", null, ContentValues().apply {
                        put("k", "sports_rows")
                        put("v", "$rev|$fromMs|$toMs|$rows|${System.currentTimeMillis()}|$SPORTS_ROWS_FORMAT|$totalTextBytes|${words.size}|${words.sumOf { it.length.toLong() * 2 }}")
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
                return ok
            } finally {
                db.endTransaction()
            }
        }

        /** Something went wrong: the table stays unfinished (never used) until the next rebuild. */
        fun abort() {
            open = false
            buffer.clear()
            bufferedTextBytes = 0L
        }
    }

    fun startSportsRows(): SportsRowsWriter = SportsRowsWriter()

    /** Removes the sports-shows table an earlier test build left behind, finished or not (up to 200,000 shows). */
    fun dropSportsRows() {
        val db = writableDatabase
        val there = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'sports_rows'", null).use { it.moveToFirst() }
        if (!there) return
        db.beginTransaction()
        try {
            db.delete("meta", "k = ?", arrayOf("sports_rows"))
            db.execSQL("DROP TABLE sports_rows")
            db.execSQL("DROP TABLE IF EXISTS sports_words")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** [scanListings] over the sports-shows table, with each show's cleaned-up title and description. */
    fun scanSportsRows(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) -> Unit
    ) {
        // Keep the original guide traversal order (the insertion order), including aliases and
        // ties, so which duplicate listing names an event stays the same as the full scan.
        val sql = "SELECT ch, start, stop, title, descr, cat, nt, nd FROM sports_rows INDEXED BY sports_rows_start WHERE start >= ? AND start < ? AND stop > ? ORDER BY rowid"
        readableDatabase.rawQuery(sql, arrayOf(fromMs.toString(), toMs.toString(), minStopMs.toString())).use { c ->
            while (c.moveToNext()) {
                onRow(
                    c.getString(0), c.getLong(1), c.getLong(2), c.getString(3),
                    if (c.isNull(4)) null else c.getString(4),
                    if (c.isNull(5)) null else c.getString(5),
                    c.getString(6), c.getString(7)
                )
            }
        }
    }

    /**
     * Gives back space left empty by deleted listings (see [SqliteCompact]), but only when most
     * of the file is empty (a guide removed, far fewer days kept). The space an updated guide's
     * old listings leave is used again by its next update, so the file isn't rewritten for that.
     */
    fun compact(): Long {
        // Anything still waiting to be cleared up goes first, so its space is given back too.
        runCatching { purgeDead(); emptyOut() }
        return SqliteCompact.compactIfWasteful(writableDatabase, "guide", emptyShare = 0.6)
    }

    fun clear() {
        changes++
        try {
            val db = writableDatabase
            db.delete("listings", null, null)
            db.delete("guide_ch", null, null)
            db.delete("guide_src", null, null)
            db.delete("guide_src_channels", null, null)
            db.delete("chan", null, null)
            db.delete("auto", null, null)
            db.delete("meta", null, null)
            runCatching { db.delete("sports_rows", null, null); db.delete("sports_words", null, null) }
        } finally {
            changes++
        }
    }

    companion object {
        /**
         * Entries that only say there's nothing listed ("No information", "No Program Guide
         * Available"…, with no description): not stored, since the guide shows a gap the same
         * way. Narrower than the placeholders guide picking counts ("To be announced", "Paid
         * programming" are still stored).
         */
        private val EMPTY_TITLES = Regex(
            """(no information|no info|no program information|no programme information|no data|no epg|""" +
                """not available|information not available|no program guide available|no programme guide available)\.?"""
        )

        fun isEmptyListing(p: EpgProgram): Boolean =
            p.description.isNullOrBlank() && p.title.length < 40 && EMPTY_TITLES.matches(p.title.trim().lowercase())

        /** Published sports index includes measured capacity metadata; legacy tables rebuild lazily. */
        internal const val SPORTS_ROWS_FORMAT = 3
        /** A guide channel made for one playlist channel's own listings (Xtream archive, no guide file). */
        const val OWN_SOURCE = "__own__"

        // A guide channel row's state.
        /** Being written by a read that hasn't finished: nothing points at it yet. */
        private const val PENDING = 0
        /** In use, with its listings stored. */
        private const val LIVE = 1
        /** Read, but no playlist channel uses it: its listings aren't kept. */
        private const val EMPTIED = 2
        /** To be deleted with its listings (replaced by a newer read, or its guide file is gone). */
        private const val DEAD = 3
    }
}

/** Longest single listing assumed when reading a time window (longer ones are very rare). */
private const val HOUR_MS = 60L * 60 * 1000
private const val MAX_SHOW_MS = 6 * HOUR_MS
private const val LIGHT_COLUMNS = "gid, start, stop, title, ep, icon, provider_id, provider_source, english_title, only_non_english"
private const val FULL_COLUMNS = "gid, start, stop, title, descr, cat, ep, icon, year, people, provider_id, provider_source, english_title, only_non_english"

/** Sports shows written to their table at a time (see [EpgDatabase.SportsRowsWriter]). */
private const val BATCH = 2_000

private const val LISTING_COLUMNS = 14
private const val LISTING_VALUES = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
/** Keep each batch below the 999-variable limit on older Android SQLite builds. */
private const val SOURCE_INSERT_ROWS = 999 / LISTING_COLUMNS

/** Guide channels asked for in one query. */
private const val GID_CHUNK = 400
/** Guide channels per query when whole descriptions are read (see [EpgDatabase.scanListingsGrouped]). */
private const val SCAN_GIDS = 32

/** Guide channels whose listings are deleted in one step. */
private const val PURGE_BATCH = 40
/** Channel links read per query: well inside one read's worth, however long the channel names. */
private const val LINK_PAGE = 1000
private const val LINK_READ_TRIES = 3
private const val LINK_READ_RETRY_MS = 150L
/** Break between clear-up steps, so the screen and guide reads get the processor and the database. */
private const val PURGE_PAUSE_MS = 30L
/** How long a background clear-up waits first, so it doesn't land while the app is opening. */
private const val CLEAR_UP_DELAY_MS = 20_000L
