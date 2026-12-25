/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sync

import android.content.Context
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.tv.settings.sharing.SharingRules
import io.mockk.mockk
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GuideBadgeSyncTest {
    private val key = "show_quality_badges"
    private val alias = "mobile_setting_v1_layout_$key"
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var parts: SyncParts

    @Before fun setup() {
        SharingPolicy.install(null) { true }
        val store = context.getSharedPreferences("badge-sync-test", Context.MODE_PRIVATE)
        store.edit().clear().commit()
        parts = SyncParts(store)
    }

    @After fun reset() {
        SharingPolicy.install(null) { true }
    }

    private fun flag(value: Boolean) = JSONObject().put("t", "b").put("v", value)
    private fun choice(value: Boolean) = JSONObject().put(key, flag(value))
    private fun JSONObject.read(name: String) = getJSONObject(name).getBoolean("v")

    @Test fun `a TV edit survives an older phone importing its layout last in either direction`() {
        val drive = LiveTvDriveSync(context, mockk(), mockk())
        for (on in listOf(true, false)) {
            val saved = choice(!on).put(alias, flag(!on))
            val view = parts.strip(saved)
            val merged = drive.merge(view, choice(on), view, false, emptySet())
            val beforeUpload = merged.toString()
            val upload = requireNotNull(parts.cloudUploadIfChanged(merged, view, saved))
            assertEquals(on, upload.read(key))
            assertEquals(on, upload.read(alias))
            assertEquals(!on, saved.read(alias))
            assertEquals(beforeUpload, merged.toString())
            // A later deliberate edit from another TV or an updated phone still wins.
            val remoteEdit = choice(!on).put(alias, flag(on))
            val next = drive.merge(merged, merged, parts.strip(remoteEdit), false, emptySet())
            assertEquals(!on, next.read(key))
        }
    }

    @Test fun `repair an existing mismatch once even when no other setting changed`() {
        val remote = choice(true).put(alias, flag(false).put("extra", 7))
        val view = parts.strip(remote)
        // A source-free view may omit entries from the full saved setup.
        remote.put("future_setting", JSONObject().put("unrecognized", true))
        val upload = requireNotNull(parts.cloudUploadIfChanged(view, view, remote))
        assertTrue(upload.read(alias))
        assertEquals(7, upload.getJSONObject(alias).getInt("extra"))
        assertTrue(upload.getJSONObject("future_setting").getBoolean("unrecognized"))
        assertFalse(remote.read(alias))
        assertNull(parts.cloudUploadIfChanged(view, view, upload))
    }

    @Test fun `disabled badge sharing leaves the remote choice and mobile layout alone`() {
        val field = requireNotNull(SharingPolicy.field("live", key))
        SharingPolicy.saveNow(SharingRules().withSync(field, 1, false))
        val saved = choice(false).put(alias, flag(true))
        val view = parts.strip(saved)
        assertFalse(view.has(key))
        assertNull(parts.cloudUploadIfChanged(view, view, saved))
        val other = parts.strip(choice(true).put("show_program_times", flag(true)))
        val upload = requireNotNull(parts.cloudUploadIfChanged(other, view, saved))
        assertFalse(upload.read(key))
        assertTrue(upload.read(alias))
        assertTrue(upload.read("show_program_times"))
    }

    @Test fun `guides picked on two devices are combined channel by channel`() {
        fun picks(vararg picks: Pair<String, String>) = JSONObject().put("epg_overrides",
            JSONObject().put("t", "str").put("v", JSONObject(picks.toMap()).toString()))
        fun merged(base: JSONObject?, local: JSONObject, remote: JSONObject): Map<String, String> {
            val result = LiveTvDriveSync(mockk(relaxed = true), mockk(), mockk()).merge(base, local, remote, false, emptySet())
            val picks = JSONObject(result.getJSONObject("epg_overrides").getString("v"))
            return picks.keys().asSequence().associateWith { picks.getString(it) }
        }
        val base = picks("same" to "g/1", "removed here" to "g/2", "removed there" to "g/3", "changed" to "g/4")
        assertEquals(
            mapOf("same" to "g/1", "changed" to "g/5", "added here" to "g/6", "added there" to "g/7"),
            merged(base,
                local = picks("same" to "g/1", "removed there" to "g/3", "changed" to "g/5", "added here" to "g/6"),
                remote = picks("same" to "g/1", "removed here" to "g/2", "changed" to "g/4", "added there" to "g/7"))
        )
        // The first sync keeps both devices' picks.
        assertEquals(mapOf("a" to "g/1", "b" to "g/2"), merged(null, picks("a" to "g/1"), picks("b" to "g/2")))
    }

    @Test fun `a separately managed phone layout is never rewritten from a shared TV key`() {
        val saved = choice(true).put(alias, flag(false))
        val view = choice(true)
        assertNull(parts.cloudUploadIfChanged(view, view, saved))
        assertFalse(saved.read(alias))
    }

    @Test fun `each legacy copy follows only its own profile in a combined Drive setup`() {
        val data = choice(false).put(alias, flag(true))
            .put(key + "_p2", flag(true)).put(alias + "_p2", flag(false))
            .put(alias + "_p3", flag(true))
            .put("mobile_setting_v1_layout_show_program_times", flag(false))
            .put("show_program_times", flag(true))
        val upload = GuideBadgeSync.forMobile(data, data)
        assertFalse(upload.read(alias))
        assertTrue(upload.read(alias + "_p2"))
        assertTrue(upload.read(alias + "_p3"))
        assertFalse(upload.read("mobile_setting_v1_layout_show_program_times"))
        assertSame(upload, GuideBadgeSync.forMobile(upload, upload))
    }

    @Test fun `never invent a mobile setting or rewrite malformed or unrelated entries`() {
        val fresh = choice(true)
        assertNull(parts.cloudUploadIfChanged(fresh, fresh, fresh))
        assertFalse(fresh.has(alias))
        val data = choice(true).put(alias, flag(false).put("v", "false"))
            .put(key + "_p2", flag(true).put("t", "str")).put(alias + "_p2", flag(false))
            .put(key + "_all", flag(true)).put(alias + "_all", flag(false))
            .put(key + "_p1_extra", flag(true)).put(alias + "_p1_extra", flag(false))
        val before = data.toString()
        assertSame(data, GuideBadgeSync.forMobile(data, data))
        assertEquals(before, data.toString())
    }
}
