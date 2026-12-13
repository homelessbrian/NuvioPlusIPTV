package com.nuvio.tv.livetv.data

import android.app.Application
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
}
