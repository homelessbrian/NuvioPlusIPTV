/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.settings.sharing

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.livetv.sync.LiveTvBackupFile
import com.nuvio.tv.music.MusicAudioQuality
import com.nuvio.tv.music.MusicSettingsStore
import com.nuvio.tv.youtube.YouTubeSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject
import kotlin.test.*

class MediaSharingTest {
    private val music = MediaSharing.MUSIC
    private val video = MediaSharing.NUTUBE
    private val autoplay = SharingCatalog.byId.getValue("$music/autoplay")
    private val quality = SharingCatalog.byId.getValue("$video/preferred_height")

    @BeforeTest fun setup() = install(SharingRules())
    @AfterTest fun reset() = install(SharingRules())

    private fun install(rules: SharingRules) {
        SharingPolicy.install(rules.encode()) { true }
    }

    @Test fun bothGroupsIncludeOnlySettingsAndTheOriginalSwitches() {
        val groups = listOf(SharingCategory.MUSIC, SharingCategory.NUTUBE)
        assertTrue(SharingOrder.categories.containsAll(groups))
        val shown = groups.flatMap(SharingOrder::fields).filter(SharingOrder::shown)
        // The Wi-Fi-only switch is gone from the settings, but still understood in older backups.
        assertEquals(8, shown.count { it.owner == music })
        assertEquals(32, shown.count { it.owner == video })
        assertEquals(setOf("music_enabled", "music_background_play", "music_while_browsing", "videos_enabled"),
            shown.filter { it.owner == "live" }.map { it.key }.toSet())
        assertTrue(MediaSharing.fields.all { it.canCopy && it.canBridge && it.directBridge })
        for (field in shown) {
            assertNotEquals(com.nuvio.tv.R.string.sharing_unknown_setting, SharingStrings.label(field))
            assertNotEquals(com.nuvio.tv.R.string.sharing_unknown_setting, SharingStrings.section(SharingOrder.section(field)))
        }
        for (owner in listOf(music, video)) {
            for (key in listOf("download_owner", "token", "history", "last_tab", "account")) {
                assertNull(SharingTransfer.bridge("settings_share_v1_tv_p1/$owner/$key"))
            }
        }
    }

    @Test fun backupPreservesTypesAndSyncChoicesEvenForLocalOnlyValues() {
        install(SharingRules().withSync(autoplay, 2, false))
        val expected = MediaSharing.fields.associateWith { field ->
            SharingValue.encode(when (field.valueType) {
                "i" -> if (field == quality) 1080 else 3
                "f" -> 1.25f
                "b" -> false
                "str" -> "HIGH"
                "s" -> setOf("sport", "music")
                else -> error(field.id)
            })
        }
        val values = buildJsonObject {
            expected.forEach { (field, value) ->
                put(SharingTransfer.wire(field, 2), SharingTransfer.entry(field, 2, value))
            }
        }
        val backup = buildJsonObject { put(SharingBackup.KEY, SharingBackup.encode(values)) }
        val bytes = LiveTvBackupFile.encode(JSONObject(backup.toString()))
        val restoredFile = assertNotNull(LiveTvBackupFile.decode(bytes))
        val data = Json.parseToJsonElement(restoredFile.data.toString()).jsonObject
        val (rules, saved) = assertNotNull(SharingBackup.decode(data))
        assertFalse(rules.canSync(autoplay, 2))
        assertFalse(rules.canSync(quality, 2))
        val restored = saved.entries.associate { (key, value) ->
            val entry = assertNotNull(SharingTransfer.incoming(key, value, force = true))
            assertEquals(2, entry.profile)
            entry.field to entry.value
        }
        assertEquals(expected, restored)
        assertNull(SharingBackup.decode(buildJsonObject {}))
    }

    @Test fun cloudHonorsEachSwitchInBothDirections() {
        val a = SharingTransfer.wire(autoplay, 2)
        val q = SharingTransfer.wire(quality, 2)
        val view = buildJsonObject {
            put(a, SharingTransfer.entry(autoplay, 2, SharingValue.encode(false)))
            put(q, SharingTransfer.entry(quality, 2, SharingValue.encode(1080)))
        }
        assertEquals(setOf(a), SharingTransfer.live(view, strip = true).keys)
        assertNull(SharingTransfer.incoming(q, view.getValue(q)))
        install(SharingRules().withSync(autoplay, 2, false).withSync(quality, 2, true))
        assertEquals(setOf(q), SharingTransfer.live(view, strip = true).keys)
        assertNull(SharingTransfer.incoming(a, view.getValue(a)))
        assertNotNull(SharingTransfer.incoming(q, view.getValue(q)))
        assertTrue(SharingPolicy.current.canSync(autoplay, 1))
    }

    @Test fun sharingIsPerFieldAndDetachingKeepsOtherProfilesTogether() {
        val rules = SharingRules().join(autoplay, 1).withScope(autoplay, 3, SharingScope.THIS_PROFILE)
        assertEquals(0, MediaSharing.slot(music, "autoplay", 2, rules))
        assertEquals(3, MediaSharing.slot(music, "autoplay", 3, rules))
        assertEquals(2, MediaSharing.slot(music, "audio_quality", 2, rules))
        assertEquals(2, MediaSharing.slot(video, "autoplay_next", 2, rules))
        assertEquals("nuvio_music_settings_p2", MediaSharing.file(music, 2))
        assertEquals("youtube_settings_2", MediaSharing.file(video, 2))
        install(rules)
        val key = SharingTransfer.wire(autoplay, 2)
        assertTrue(SharingTransfer.isShared(key))
        val entry = SharingTransfer.entry(autoplay, 2, SharingValue.encode(false))
        assertTrue(assertNotNull(SharingTransfer.incoming(key, entry)).shared)
        assertFailsWith<IllegalArgumentException> {
            SharingTransfer.incoming(SharingTransfer.wire(autoplay, 3), entry, force = true)
        }
    }

    @Test fun switchesTravelEvenWhenTheSettingStaysLocal() {
        val off = AccountSwitches.choose(SharingRules(), autoplay, 2, false)
        val received = AccountSwitches.receive(SharingRules(), AccountSwitches.read(AccountSwitches.encode(off)))
        assertFalse(received.canSync(autoplay, 2))
        val on = AccountSwitches.choose(off, autoplay, 2, true)
        val updated = AccountSwitches.receive(received, AccountSwitches.read(AccountSwitches.encode(on)))
        assertTrue(updated.canSync(autoplay, 2))
    }

    @Test fun coldMusicSettingsAndNuTubeHomeUseTheirOwnProfileAndGroupStores() {
        val app = mockk<Context>()
        val personal = mockk<SharedPreferences>(relaxed = true)
        val together = mockk<SharedPreferences>(relaxed = true)
        val videoOnly = mockk<SharedPreferences>(relaxed = true)
        val videoShared = mockk<SharedPreferences>(relaxed = true)
        every { app.applicationContext } returns app
        every { app.getSharedPreferences("nuvio_music_settings_p2", 0) } returns personal
        every { app.getSharedPreferences("nuvio_music_settings_p0", 0) } returns together
        every { app.getSharedPreferences("youtube_settings_2", 0) } returns videoOnly
        every { app.getSharedPreferences("youtube_settings_0", 0) } returns videoShared
        every { personal.getString("audio_quality", null) } returns "LOW"
        every { personal.getBoolean("autoplay", true) } returns false
        every { together.getBoolean("autoplay", true) } returns true
        every { videoShared.getBoolean("continue_watching_home", false) } returns true
        val home = SharingCatalog.byId.getValue("$video/continue_watching_home")
        val cold = MusicSettingsStore(2).apply { init(app) }
        assertFalse(cold.autoplay.value)
        assertFalse(YouTubeSettings.homeEnabled(app, 2))
        install(SharingRules().join(autoplay, 2).join(home, 2))
        val switched = MusicSettingsStore(2).apply { init(app) }
        assertEquals(MusicAudioQuality.LOW, switched.audioQuality.value)
        assertTrue(switched.autoplay.value)
        assertTrue(YouTubeSettings.homeEnabled(app, 2))
        switched.setAutoplay(false)
        verify { together.edit().putBoolean("autoplay", false) }
        verify(exactly = 0) { personal.edit() }
    }

    @Test fun rejectIncorrectTypesAndUnsafeSpeedBeforeApplying() {
        for ((field, value) in listOf(autoplay to "true", SharingCatalog.byId.getValue("$video/playback_speed") to 0f)) {
            val entry = SharingTransfer.entry(field, 1, SharingValue.encode(value))
            assertFailsWith<IllegalArgumentException> {
                SharingTransfer.incoming(SharingTransfer.wire(field, 1), entry, force = true)
            }
        }
    }
}
