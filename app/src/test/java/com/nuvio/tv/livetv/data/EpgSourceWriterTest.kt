package com.nuvio.tv.livetv.data

import android.database.sqlite.SQLiteException
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgProgram
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Real SQLite staging/publication and failure recovery, including multi-row statement tails. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class EpgSourceWriterTest {
    private lateinit var database: EpgDatabase
    private val source = "fixture-source"
    private val xid = "fixture-channel"
    private val channel = "playlist|fixture-channel|Channel"

    @Before fun openDatabase() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("livetv_guide2.db")
        database = EpgDatabase(context)
    }

    @After fun closeDatabase() { database.close() }

    @Test fun `only effective guide and alias changes invalidate the listing revision`() {
        val old = seedLive()
        val alias = "$channel alias"
        val link = EpgDatabase.GuideLink(source, xid)
        val links = linkedMapOf(channel to link, alias to link)
        database.applyGuide("first", links, emptyMap(), null, listOf(source))
        val original = database.revision()

        database.applyGuide("metadata", links, mapOf(channel to EpgAssignment(source, xid)), "parts", listOf(source))
        assertEquals(original, database.revision())
        assertEquals("metadata", database.fingerprint())
        assertEquals("parts", database.parts())
        assertEquals(EpgAssignment(source, xid), database.autoMatches()[channel])
        assertEquals(old, database.channelRange(alias, -1, Long.MAX_VALUE))

        database.applyGuide("reordered", linkedMapOf(alias to link, channel to link), emptyMap(), null, listOf(source))
        assertNotEquals(original, database.revision())
        val reordered = database.revision()
        assertTrue(database.autoMatches().isEmpty())

        val changed = old.map { it.copy(title = "Updated ${it.title}") }
        val writer = database.startSource(source)
        writer.add(xid, changed, { false })
        writer.finish("changed guide", channels(), setOf(xid))
        val published = database.revision()
        assertNotEquals(reordered, published)
        database.applyGuide("new listing metadata", linkedMapOf(alias to link, channel to link), emptyMap(), null, listOf(source))
        assertEquals(published, database.revision())
        assertEquals(changed, database.channelRange(channel, -1, Long.MAX_VALUE))
    }

    @Test fun `reused emptied guide links conservatively invalidate the listing revision`() {
        seedLive()
        database.applyGuide("without links", emptyMap(), emptyMap(), null, listOf(source))
        val links = mapOf(channel to EpgDatabase.GuideLink(source, xid))
        database.applyGuide("link to the emptied guide", links, emptyMap(), null, listOf(source))
        val emptied = database.revision()

        database.applyGuide("metadata of the emptied guide", links, emptyMap(), null, listOf(source))

        assertNotEquals(emptied, database.revision())
    }

    @Test fun `source refresh tracks old and new start windows including alias shifts`() {
        val old = seedLive()
        val link = EpgDatabase.GuideLink(source, xid, -100)
        val alias = EpgDatabase.GuideLink(source, xid, 200)
        database.applyGuide("first", linkedMapOf(channel to link, "alias" to alias), emptyMap(), null, listOf(source))
        val before = database.revision()
        val new = old.map { it.copy(startMs = it.startMs + 1_000_000, stopMs = it.stopMs + 1_000_000) }
        database.startSource(source).apply {
            add(xid, new, { false })
            finish("replacement", channels(), setOf(xid))
        }
        val after = database.revision()
        assertEquals(
            listOf(old.minOf { it.startMs } - 100..old.maxOf { it.startMs } + 200,
                new.minOf { it.startMs } - 100..new.maxOf { it.startMs } + 200),
            database.changedSourceStarts(before, after),
        )
        database.deleteChannels(listOf("alias"))
        assertNull(database.changedSourceStarts(before, database.revision()))
    }

    @Test fun `batch boundaries and changing tails preserve every field including null resets`() {
        for (size in listOf(0, 1, 70, 71, 72, 83, 100, 142, 177, 1)) {
            val expected = List(size) { program(it) }
            val writer = database.startSource(source)
            writer.add(xid, expected, { false })
            assertEquals(size.toLong() to (expected.maxOfOrNull { it.stopMs } ?: 0L), writer.progress())
            val meta = writer.finish("size-$size", channels(), setOf(xid)).getValue(xid)
            assertEquals(size, meta.count)
            assertTrue(meta.hasRows)
            assertEquals(expected, stored(xid))
            publish()
            assertEquals(expected, database.channelRange(channel, -1, Long.MAX_VALUE))
            assertClean()
        }
    }

    @Test fun `one insert batch can contain many different guide channels`() {
        val expected = (0 until 75).associate { "station-$it" to program(it) }
        database.startSource(source).apply {
            expected.forEach { (station, listing) -> add(station, listOf(listing), { false }) }
            finish("many short schedules", emptyList(), expected.keys)
        }
        expected.forEach { (station, listing) -> assertEquals(listOf(listing), stored(station)) }
        assertClean()
    }

    @Test fun `split runs keep the first listing in a repeated slot while count-only channels keep metadata`() {
        val writer = database.startSource(source)
        val first = List(81) { program(it).copy(startMs = 1000, stopMs = 2000) }
        val last = List(83) { program(81 + it).copy(startMs = 1000, stopMs = 2000) }
        val other = List(79) { program(200 + it) }
        val counted = List(100) { program(1000 + it).copy(title = if (it % 2 == 0) "Placeholder" else "Real") }
        writer.add(xid, first, { false })
        writer.add("other", other, { false })
        writer.add(xid, last, { false })
        writer.add("count-only", counted, { it == "Placeholder" }, keepRows = false)
        assertEquals(243L to other.maxOf { it.stopMs }, writer.progress())
        val meta = writer.finish("split", channels() + Triple("other", listOf("Other"), null), setOf(xid, "other", "count-only", "empty"))
        assertEquals(listOf(first.first()), stored(xid))
        assertEquals(other, stored("other"))
        assertTrue(stored("count-only").isEmpty())
        assertFalse(meta.getValue("count-only").hasRows)
        assertEquals(100, meta.getValue("count-only").count)
        assertEquals(50, meta.getValue("count-only").placeholders)
        assertEquals(counted.maxOf { it.stopMs }, meta.getValue("count-only").lastStop)
        assertEquals(0, meta.getValue("empty").count)
        assertTrue(meta.getValue("empty").hasRows)
        assertEquals(listOf(xid, "other"), database.sourceChannels(source).map { it.first })
        assertEquals(1 + other.size, scalar("SELECT COUNT(*) FROM listings").toInt())
        assertClean()
    }

    @Test fun `a finished read leaves removing the old listings for later`() {
        val old = seedLive()
        database.startSource(source).apply { add(xid, listOf(program(500)), { false }); finish("next", channels(), setOf(xid)) }
        assertEquals(old.size.toLong(), scalar("SELECT COUNT(*) FROM listings WHERE gid IN (SELECT gid FROM guide_ch WHERE state = 3)"))
        assertEquals(listOf(program(500)), database.channelRange(channel, -1, Long.MAX_VALUE))
        database.clearUpNow()
        assertEquals(1L, scalar("SELECT COUNT(*) FROM listings"))
    }

    @Test fun `the next guide read clears what the last one left`() {
        seedLive()
        database.startSource(source).apply { add(xid, listOf(program(500)), { false }); finish("next", channels(), setOf(xid)) }
        database.startSource("other").abort()
        assertEquals(0L, scalar("SELECT COUNT(*) FROM guide_ch WHERE state = 3"))
    }

    @Test fun `abort removes an already committed staging chunk and keeps the old live guide`() {
        val old = seedLive()
        val oldState = database.sourceState(source)!!
        val oldRevision = database.revision()
        val writer = database.startSource(source)
        writer.add(xid, List(50_000) { program(it).copy(title = "Pending $it") }, { false })
        // SourceWriter committed this chunk, then opened its next transaction. It still
        // must not replace the published source, even for readers on another connection.
        assertEquals(50_000L, scalar("SELECT COUNT(*) FROM listings WHERE gid IN (SELECT gid FROM guide_ch WHERE state = 0)"))
        val reader = Executors.newSingleThreadExecutor()
        try {
            assertEquals(old, reader.submit<List<EpgProgram>> {
                database.channelRange(channel, -1, Long.MAX_VALUE)
            }.get(5, TimeUnit.SECONDS))
        } finally { reader.shutdownNow() }
        assertEquals(oldState.stamp, database.sourceState(source)!!.stamp)
        writer.add(xid, List(81) { program(50_000 + it) }, { false })
        writer.abort()
        assertThrows(IllegalStateException::class.java) { writer.add(xid, listOf(program(0)), { false }) }
        assertEquals(old, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertEquals(oldRevision, database.revision())
        assertEquals(oldState.stamp, database.sourceState(source)!!.stamp)
        assertClean()
        assertNextImportWorks()
    }

    @Test fun `a real SQL failure rolls back its whole batch and abort preserves the old guide`() {
        val old = seedLive()
        val revision = database.revision()
        database.writableDatabase.execSQL("""CREATE TRIGGER reject_listing BEFORE INSERT ON listings
            WHEN NEW.title = 'reject' BEGIN SELECT RAISE(ABORT, 'fixture insert failure'); END""")
        val writer = database.startSource(source)
        val rejected = List(161) { program(it).copy(title = if (it == 110) "reject" else "New $it") }
        try {
            assertThrows(SQLiteException::class.java) { writer.add(xid, rejected, { false }) }
            // The first full batch is staged. SQLite's default ABORT undid every row in
            // the second statement, including its successful prefix before row 110.
            assertEquals(71L, scalar("SELECT COUNT(*) FROM listings WHERE gid IN (SELECT gid FROM guide_ch WHERE state = 0)"))
        } finally { writer.abort() }
        assertEquals(old, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertEquals(revision, database.revision())
        assertEquals("old", database.sourceState(source)!!.stamp)
        assertClean()
        database.writableDatabase.execSQL("DROP TRIGGER reject_listing")
        assertNextImportWorks()
    }

    @Test fun `a failure during publication leaves old mappings and permits a later import`() {
        val old = seedLive()
        val revision = database.revision()
        database.writableDatabase.execSQL("""CREATE TRIGGER reject_publication BEFORE UPDATE OF state ON guide_ch
            WHEN OLD.state = 0 AND NEW.state = 1 BEGIN SELECT RAISE(ABORT, 'fixture publication failure'); END""")
        val writer = database.startSource(source)
        writer.add(xid, List(100) { program(it).copy(title = "Replacement $it") }, { false })
        try {
            assertThrows(SQLiteException::class.java) { writer.finish("failed", channels(), setOf(xid)) }
        } finally { writer.abort() }
        assertEquals(old, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertEquals(revision, database.revision())
        assertEquals("old", database.sourceState(source)!!.stamp)
        assertClean()
        database.writableDatabase.execSQL("DROP TRIGGER reject_publication")
        assertNextImportWorks()
    }

    @Test fun `the single-row assignment and archive paths keep complete values and shifts`() {
        val expected = List(3) { program(it) }
        val shift = 10_000L
        database.setChannels("assigned", setOf(channel), mapOf(channel to EpgDatabase.GuideLink(source, xid, shift)),
            mapOf("$source\u0000$xid" to expected), { false })
        assertEquals(expected.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) },
            database.channelRange(channel, -1, Long.MAX_VALUE))
        val archive = List(2) { program(100 + it) }
        database.putChannelRange(channel, 100_000 + shift, 200_000 + shift,
            archive.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) })
        assertEquals(archive.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) },
            database.channelRange(channel, 100_000 + shift, 200_000 + shift))
    }

    @Test fun `batched replacement keeps omitted past shows and replaces past placeholders`() {
        val minute = 60_000L
        val now = System.currentTimeMillis()
        val old = List(83) { i -> program(i).copy(
            startMs = now - (200 - i) * minute, stopMs = now - (199 - i) * minute
        ) }
        database.startSource(source).apply {
            add(xid, old, { false })
            finish("past-old", channels(), setOf(xid))
        }
        publish()
        // One full SQL batch and one tail. The provider omits two old shows and puts
        // a placeholder over the third: the current upstream retention rules keep all three.
        val fresh = old.take(80).map { it.copy(title = "Fresh ${it.title}") } +
            old[81].copy(title = "No information", description = null)
        database.startSource(source).apply {
            add(xid, fresh, { it == "No information" })
            finish("past-new", channels(), setOf(xid), keepFrom = now - 240 * minute,
                isPlaceholder = { it == "No information" })
        }
        val expected = fresh.take(80) + old.drop(80)
        // Carried-over rows keep their old rowids. The public channelRange check below verifies guide order.
        assertEquals(expected, stored(xid).sortedBy { it.startMs })
        assertEquals(expected, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertEquals("past-new", database.sourceState(source)!!.stamp)
        assertClean()
    }

    /** "a" stored with a show the file has and one that aired and it no longer has, "b" only counted. */
    private fun seedCountedOnly(): Pair<List<EpgProgram>, Long> {
        val hour = 3_600_000L
        val now = System.currentTimeMillis()
        val aired = program(1).copy(startMs = now - 24 * hour, stopMs = now - 23 * hour, title = "Yesterday")
        val current = program(2).copy(startMs = now - hour, stopMs = now + hour, title = "Now")
        database.startSource(source).apply {
            add("a", listOf(aired, current), { false }); finish("before", twoChannels(), setOf("a", "b"))
        }
        database.startSource(source).apply {
            add("a", listOf(current), { false }); add("b", listOf(program(3)), { false }, keepRows = false)
            finish("same file", twoChannels(), setOf("a", "b"), keepFrom = now - 48 * hour)
        }
        assertEquals(listOf(aired, current), stored("a").sortedBy { it.startMs })
        return listOf(aired, current) to gidOf("a")
    }
    private fun twoChannels() = listOf("a", "b").map { Triple(it, listOf("Name $it"), null) }
    private fun gidOf(id: String) = scalar("SELECT gid FROM guide_ch WHERE src = '$source' AND xid = '$id' AND state IN (1,2)")
    private fun storedState() = database.sourceState(source)!!.let { Triple(it.stamp, it.made, it.listed) } to database.sourceChannels(source)

    @Test fun `a partial read replaces only its own guide channels`() {
        val (shows, gid) = seedCountedOnly()
        val state = storedState()
        val counted = gidOf("b")
        val meta = database.startSource(source, only = setOf("b")).run {
            add("a", listOf(program(9)), { false }) // not asked for
            add("b", listOf(program(3)), { false })
            finish("ignored", emptyList(), setOf("b"), keepFrom = 1L)
        }
        assertEquals(setOf("b"), meta.keys)
        assertTrue(meta.getValue("b").hasRows)
        assertEquals(gid, gidOf("a"))
        assertEquals(shows, stored("a").sortedBy { it.startMs })
        assertEquals(listOf(program(3)), stored("b"))
        assertNotEquals(counted, gidOf("b"))
        assertTrue(database.sourceState(source)!!.meta.getValue("b").hasRows)
        assertEquals(state, storedState())
    }

    @Test fun `a partial read moves the playlist channels of its own guide channels only`() {
        seedCountedOnly()
        val other = "playlist|other|Other"
        database.applyGuide("fingerprint", mapOf(channel to EpgDatabase.GuideLink(source, "a"), other to EpgDatabase.GuideLink(source, "b")),
            emptyMap(), null, listOf(source))
        val before = database.channelRange(channel, -1, Long.MAX_VALUE)
        database.startSource(source, only = setOf("b")).apply {
            add("b", listOf(program(3)), { false }); finish("ignored", emptyList(), setOf("b"))
        }
        assertEquals(before, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertEquals(listOf(program(3)), database.channelRange(other, -1, Long.MAX_VALUE))
    }

    @Test fun `an aborted partial read changes nothing`() {
        val (shows, gid) = seedCountedOnly()
        val state = storedState()
        val counted = gidOf("b")
        database.startSource(source, only = setOf("b")).apply { add("b", listOf(program(3)), { false }); abort() }
        assertEquals(gid, gidOf("a"))
        assertEquals(shows, stored("a").sortedBy { it.startMs })
        assertEquals(counted, gidOf("b"))
        assertFalse(database.sourceState(source)!!.meta.getValue("b").hasRows)
        assertEquals(state, storedState())
        assertClean()
    }

    @Test fun `a guide channel picked while the clean-up runs keeps its listings`() {
        val db = database.writableDatabase
        // More than one batch of guide channels nobody uses (state 2), each with a listing.
        repeat(60) { i ->
            db.execSQL("INSERT INTO guide_ch (gid, src, xid, state) VALUES (${i + 1}, '$source', 'unused-$i', 2)")
            db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (${i + 1}, 1, 2, 'Show $i')")
        }
        // While the first batch goes, the last one is picked again (state 1) with its listings stored.
        db.execSQL("CREATE TRIGGER picked AFTER DELETE ON listings WHEN OLD.gid = 1 BEGIN UPDATE guide_ch SET state = 1 WHERE gid = 60; END")
        EpgDatabase::class.java.getDeclaredMethod("emptyOutNow").apply { isAccessible = true }.invoke(database)
        assertEquals(1L, scalar("SELECT COUNT(*) FROM listings"))
        assertEquals(60L, scalar("SELECT gid FROM listings"))
    }

    @Test fun `gapped archive replacement keeps complete shifted shows between returned rows`() {
        val old = List(5) { program(it) }
        val shift = 10_000L
        database.setChannels("gapped", setOf(channel), mapOf(channel to EpgDatabase.GuideLink(source, xid, shift)),
            mapOf("$source\u0000$xid" to old), { false })
        val replacement = listOf(old.first().copy(title = "Archive first"), old.last().copy(title = "Archive last"))
        database.putChannelRange(channel, shift, shift + 5_000,
            replacement.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) })
        val expected = (listOf(replacement.first()) + old.subList(1, 4) + replacement.last())
            .map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
        assertEquals(expected, database.channelRange(channel, -1, Long.MAX_VALUE))
    }

    @Test fun `final source write event exposes the committed revision to a separate WAL reader`() = runBlocking {
        seedLive()
        val before = database.revision()
        val reader = Executors.newSingleThreadExecutor()
        val seen = ArrayList<Long>()
        val observing = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            database.writeEvents.collect {
                seen += reader.submit<Long> { database.revision() }.get(5, TimeUnit.SECONDS)
            }
        }
        try {
            database.startSource(source).apply {
                add(xid, listOf(program(0).copy(title = "Committed replacement")), { false })
                finish("committed-new", channels(), setOf(xid))
            }
            val committed = database.revision()
            assertNotEquals(before, committed)
            assertEquals(committed, seen.last())
        } finally {
            observing.cancelAndJoin()
            reader.shutdownNow()
        }
    }

    @Test fun `xmltv title language evidence survives full and light database reads`() {
        val titles = listOf(
            """<title lang="es">Final española</title><title lang="EN-US">Spanish final</title><new/>""",
            """<title lang="en">English first</title><title lang="fr">Autre titre</title>""",
            """<title lang="fr">Le match</title><title lang="de">Das Spiel</title>""",
            """<title lang="es">La final</title><title>Final</title>""",
            """<title lang="und">Derby</title>""",
            """<title lang="eng">English only</title>""",
            """<title lang="bul">Финал</title>""",
            """<title lang="en">Прямая трансляция</title><title lang="en-US">Live basketball</title>""",
            """<title lang="fr">Les Lions</title><title lang="en">Прямая трансляция</title>""",
            """<title>مباراة اليوم</title><title>Evening football</title>""",
            """<title>Barcelona vs Lyon</title><title lang="en">Прямая трансляция</title>""",
            """<title lang="fr">Les Lions</title><title>مباراة اليوم</title>""",
            """<title lang="en">Hokej na ledu (M): Bruins - Canucks</title><title lang="en-US">Bruins at Canucks</title>"""
        )
        fun time(hour: Int) = "20261130" + hour.toString().padStart(2, '0') + "0000 +0000"
        val xml = titles.mapIndexed { i, fields ->
            """<programme channel="$xid" start="${time(i)}" stop="${time(i + 1)}">$fields</programme>"""
        }.joinToString("", "<tv>", "</tv>")
        val parsed = XmltvParser.parse(xml.byteInputStream(), 0L, Long.MAX_VALUE) { setOf(xid) }
        assertNull(parsed.error)
        val shows = parsed.programs.getValue(xid)
        assertEquals(listOf("Final española (New)", "English first", "Le match", "La final", "Derby", "English only",
            "Финал", "Прямая трансляция", "Les Lions", "مباراة اليوم", "Barcelona vs Lyon", "Les Lions",
            "Hokej na ledu (M): Bruins - Canucks"), shows.map { it.title })
        assertEquals(listOf("Spanish final (New)", "English first", null, "Final", null, "English only",
            null, "Live basketball", null, "Evening football", null, null, "Bruins at Canucks"), shows.map { it.englishTitle })
        assertEquals(listOf(false, false, true, false, false, false, true, false, true, false, false, true, false), shows.map { it.onlyNonEnglishTitles })
        database.startSource(source).apply {
            add(xid, shows, { false })
            finish("multilingual", channels(), setOf(xid))
        }
        publish()
        assertEquals(shows, database.channelRange(channel, 0L, Long.MAX_VALUE))
        assertEquals(shows, database.range(0L, Long.MAX_VALUE, channel, light = true).getValue(channel))
    }

    @Test fun `pre-language rows survive upgrade and aborted reparse until the source commits`() {
        val old = seedLive()
        val context = RuntimeEnvironment.getApplication()
        database.writableDatabase.apply {
            execSQL("ALTER TABLE listings RENAME TO seeded_listings")
            execSQL("""CREATE TABLE listings (gid INTEGER NOT NULL, start INTEGER NOT NULL,
                stop INTEGER NOT NULL, title TEXT NOT NULL, descr TEXT, cat TEXT, ep TEXT, icon TEXT,
                year INTEGER, people TEXT, provider_id TEXT, provider_source TEXT)""")
            execSQL("""INSERT INTO listings SELECT gid, start, stop, title, descr, cat, ep, icon,
                year, people, provider_id, provider_source FROM seeded_listings""")
            execSQL("DROP TABLE seeded_listings")
            execSQL("CREATE INDEX listings_gid_start ON listings(gid, start)")
            version = 2
        }
        database.close()
        database = EpgDatabase(context)
        assertTrue(database.hasPendingTitleMigration())
        assertEquals(old, database.channelRange(channel, -1, Long.MAX_VALUE))
        val updated = old.map { it.copy(englishTitle = "English fixture") }
        database.startSource(source).apply {
            add(xid, updated, { false })
            abort()
        }
        assertTrue(database.hasPendingTitleMigration())
        assertEquals(old, database.channelRange(channel, -1, Long.MAX_VALUE))
        database.startSource(source).apply {
            add(xid, updated, { false })
            finish("updated", channels(), setOf(xid))
        }
        assertFalse(database.hasPendingTitleMigration())
        assertEquals(updated, database.channelRange(channel, -1, Long.MAX_VALUE))
    }

    @Test fun `existing language choices can be recomputed from retained XMLTV after an upgrade`() {
        val old = seedLive()
        assertFalse(database.hasPendingTitleMigration())
        database.writableDatabase.version = 3
        database.close()
        database = EpgDatabase(RuntimeEnvironment.getApplication())

        assertTrue(database.hasPendingTitleMigration())
        assertEquals(old, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertNextImportWorks()
        assertFalse(database.hasPendingTitleMigration())
    }

    private fun seedLive(): List<EpgProgram> {
        val old = listOf(program(0).copy(title = "Old live guide"))
        database.startSource(source).apply {
            add(xid, old, { false })
            finish("old", channels(), setOf(xid))
        }
        publish()
        return old
    }

    private fun publish() = database.applyGuide("fingerprint", mapOf(channel to EpgDatabase.GuideLink(source, xid)),
        mapOf(channel to EpgAssignment(source, xid)), null, listOf(source))

    private fun assertNextImportWorks() {
        val expected = List(83) { program(it) }
        database.startSource(source).apply {
            add(xid, expected, { false })
            finish("recovered", channels(), setOf(xid))
        }
        assertEquals(expected, database.channelRange(channel, -1, Long.MAX_VALUE))
        assertEquals("recovered", database.sourceState(source)!!.stamp)
        assertClean()
    }

    private fun channels() = listOf(Triple(xid, listOf("Fixture", "Alias"), "https://fixture.invalid/icon"))

    private fun assertClean() {
        database.clearUpNow()
        assertFalse(database.writableDatabase.inTransaction())
        assertEquals(0L, scalar("SELECT COUNT(*) FROM guide_ch WHERE state IN (0,3)"))
        assertEquals(0L, scalar("SELECT COUNT(*) FROM listings l LEFT JOIN guide_ch g ON g.gid = l.gid WHERE g.gid IS NULL"))
    }

    private fun scalar(sql: String): Long = database.readableDatabase.rawQuery(sql, null).use {
        assertTrue(it.moveToFirst()); it.getLong(0)
    }

    /** Read in actual insertion order, covering tied timestamps without mirroring the writer. */
    private fun stored(id: String): List<EpgProgram> = database.readableDatabase.rawQuery("""
        SELECT l.start, l.stop, l.title, l.descr, l.cat, l.ep, l.icon, l.year, l.people, l.provider_id, l.provider_source
        FROM listings l JOIN guide_ch g ON g.gid = l.gid WHERE g.src = ? AND g.xid = ? AND g.state = 1 ORDER BY l.rowid
    """.trimIndent(), arrayOf(source, id)).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(EpgProgram(cursor.getLong(0), cursor.getLong(1), cursor.getString(2),
                cursor.getString(3), cursor.getString(4), cursor.getString(5), cursor.getString(6),
                if (cursor.isNull(7)) null else cursor.getInt(7), cursor.getString(8)?.split('\u001F').orEmpty(),
                cursor.getString(9), cursor.getString(10)))
        }
    }

    private fun program(index: Int) = EpgProgram(index * 1000L, (index + 1) * 1000L, "Programme $index",
        description = if (index % 2 == 0) "Description Café 🚀 $index" else null,
        category = if (index % 2 == 0) "Category" else null,
        episode = if (index % 2 == 0) "S1 E$index" else null,
        icon = if (index % 2 == 0) "https://fixture.invalid/icon/$index" else null,
        year = if (index % 2 == 0) 2020 else null,
        people = if (index % 2 == 0) listOf("Actor $index", "Director") else emptyList(),
        providerProgramId = if (index % 2 == 0) "provider-$index" else null,
        providerSourceIdentity = if (index % 2 == 0) "portal" else null)
}
