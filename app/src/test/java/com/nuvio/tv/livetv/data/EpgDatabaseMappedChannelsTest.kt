package com.nuvio.tv.livetv.data

import android.app.Application
import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EpgDatabaseMappedChannelsTest {
    @Test
    fun mappedKeysReadAllPagesWithoutBuildingGuideGroups() {
        val guide = EpgDatabase(RuntimeEnvironment.getApplication())
        try {
            val keys = (1..2101).map { "channel-$it" }.toSet()
            val db = guide.writableDatabase
            db.beginTransaction()
            try {
                db.compileStatement("INSERT INTO chan (ch, gid, sh) VALUES (?, ?, ?)").use { insert ->
                    keys.forEachIndexed { index, key ->
                        insert.bindString(1, key)
                        insert.bindLong(2, (index % 37).toLong())
                        insert.bindLong(3, if (index % 2 == 0) 0L else 3_600_000L)
                        insert.executeInsert()
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            assertEquals(keys, guide.mappedChannels())
            val priority = (1800..2250).map { "channel-$it" }
            assertEquals(keys.intersect(priority.toSet()), guide.mappedChannels(priority))
            val fullGuideGroups = EpgDatabase::class.java.getDeclaredField("allGroupsCache")
            fullGuideGroups.isAccessible = true
            assertNull("Reading keys must leave the full-guide groups cache empty", fullGuideGroups.get(guide))
        } finally {
            guide.close()
        }
    }

    @Test fun searchIgnoresTheCaseOfLettersOutsideAToZ() {
        val guide = EpgDatabase(RuntimeEnvironment.getApplication())
        try {
            val slot = 1_800_000L
            val titles = listOf("ÉMISSION du soir", "Новости", "100% Ünal_1", "Emission du soir")
            guide.putChannelRange("live", 0, titles.size * slot, titles.mapIndexed { i, t -> EpgProgram(i * slot, (i + 1) * slot, t) })
            fun search(text: String) = guide.titleAirings(0, titles.size * slot, text, listOf("live"), 10).map { it.second.title }
            fun words(vararg text: String) = guide.findByWords(0, titles.size * slot, 0, text.toList()).map { it.second.title }
            for (find in listOf<(String) -> List<String>>({ search(it) }, { words(it) })) {
                assertEquals(listOf(titles[0]), find("émission"))
                assertEquals(listOf(titles[1]), find("НОВОСТИ"))
                assertEquals(listOf(titles[2]), find("% üNAL_"))
                assertEquals(listOf(titles[3]), find("EMISSION"))
            }
            assertEquals(listOf(titles[1], titles[3]), words("новости", "emission").sortedByDescending { it })
        } finally {
            guide.close()
        }
    }

    @Test fun expiredHitsDoNotCrowdOutLiveShowsOrHideAReplayOnASharedGuide() {
        val guide = EpgDatabase(RuntimeEnvironment.getApplication())
        try {
            val slot = 1_800_000L
            val now = 160 * slot
            val shows = (0..161).map { i -> EpgProgram(i * slot, (i + 1) * slot, "News $i") }
            guide.putChannelRange("live", 0, 162 * slot, shows)
            guide.writableDatabase.execSQL("INSERT INTO chan (ch, gid, sh) SELECT 'replay', gid, sh FROM chan WHERE ch = 'live'")
            val hits = guide.titleAirings(0, 162 * slot, "News", listOf("live", "replay"), 150) { key, p ->
                p.stopMs > now || (key == "replay" && p.startMs >= now - slot)
            }
            assertEquals(listOf("replay", "live", "live"), hits.map { it.first })
            assertEquals(listOf("News 159", "News 160", "News 161"), hits.map { it.second.title })
        } finally {
            guide.close()
        }
    }
}
