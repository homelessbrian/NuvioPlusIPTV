package com.nuvio.tv.livetv.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** The whole-guide read Sports searches with, on a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class EpgGuideReadTest {
    private data class Show(val channels: Set<String>, val start: Long, val stop: Long, val title: String, val descr: String?, val cat: String?)

    private lateinit var database: EpgDatabase
    private val hour = 3_600_000L
    private val begin = 10_000_000L

    @Before fun open() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("livetv_guide2.db")
        database = EpgDatabase(context)
    }

    @After fun close() = database.close()

    @Test fun `every show comes once with its exact text and in order`() {
        val db = database.writableDatabase
        // More guide channels than one query asks for, and more text than Android hands over in one go.
        val long = "Une très longue description. ".repeat(400)
        val expected = ArrayList<Show>()
        db.beginTransaction()
        try {
            for (gid in 100..170) {
                db.execSQL("INSERT INTO chan (ch, gid, sh) VALUES (?, ?, 0), (?, ?, 0)", arrayOf<Any>("c$gid", gid, "d$gid", gid))
                repeat(12) { i ->
                    val start = begin + i * hour
                    val title = "Show $gid $i"
                    val descr = when (i % 4) { 0 -> null; 1 -> ""; 2 -> "L’équipe ᴸᴵⱽᴱ $i"; else -> long + gid }
                    val cat = if (i % 3 == 0) null else "Sport $i"
                    db.execSQL("INSERT INTO listings (gid, start, stop, title, descr, cat) VALUES (?, ?, ?, ?, ?, ?)",
                        arrayOf<Any?>(gid, start, start + hour, title, descr, cat))
                    if (i in 2..9) expected += Show(setOf("c$gid", "d$gid"), start, start + hour, title, descr, cat)
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        val seen = ArrayList<Show>()
        database.scanListingsGrouped(begin + 2 * hour, begin + 10 * hour, 0) { channels, start, stop, title, descr, cat ->
            assertEquals(2, channels.size)
            seen += Show(channels.toSet(), start, stop, title, descr, cat)
        }
        assertEquals(expected, seen)
    }

    @Test fun `a sports table an earlier build left is removed and the guide stays`() {
        val db = database.writableDatabase
        db.execSQL("INSERT INTO chan (ch, gid, sh) VALUES ('a', 1, 0)")
        db.execSQL("INSERT INTO listings (gid, start, stop, title) VALUES (1, 1000, 2000, 'Darts')")
        database.dropSportsRows() // None yet: nothing to do.
        val writer = database.startSportsRows()
        writer.add("a", 1000, 2000, "Darts", null, null, " darts ", "")
        writer.finish(database.revision(), 0, 3000, listOf("darts"))
        assertEquals(1, database.sportsRowsInfo()?.rows)
        database.dropSportsRows()
        assertNull(database.sportsRowsInfo())
        val seen = ArrayList<String>()
        database.scanListingsGrouped(0, 3000, 0) { _, _, _, title, _, _ -> seen += title }
        assertEquals(listOf("Darts"), seen)
    }
}
