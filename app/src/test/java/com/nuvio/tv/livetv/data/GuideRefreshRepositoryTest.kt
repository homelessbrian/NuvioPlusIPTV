package com.nuvio.tv.livetv.data

import android.app.Application
import android.content.Context
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.*
import com.nuvio.tv.livetv.stalker.StalkerGateway
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

/** Real HTTP downloads, playlist/XML parsing, and SQLite publication. No provider/account data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GuideRefreshRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: LiveTvRepository
    private lateinit var database: EpgDatabase
    private lateinit var owner: CoroutineScope
    private lateinit var queue: GuideRefreshQueue
    private var sources = emptyList<PlaylistSource>()
    private var guides = emptyList<EpgSource>()
    private var secondRequested: CountDownLatch? = null
    private var releaseSecond: CountDownLatch? = null
    private val fixtureNow = System.currentTimeMillis()
    private var title = "Fixture programme"
    private var transport = "first"
    private var guideDownloads = 0
    /** Path -> what the server answers there instead of the usual fixture. */
    private val bodies = java.util.concurrent.ConcurrentHashMap<String, () -> String>()
    private val prefs = mockk<LiveTvPreferences>(relaxed = true)

    @Before fun setup() {
        // TV's data-only JVM target does not package app string resources.
        val labels = mockk<Context>(relaxed = true)
        every { labels.getString(any(), *anyVararg()) } returns "Fixture update status"
        mockkStatic("com.nuvio.tv.core.util.AppLocaleContextKt")
        every { any<Context>().withAppLocale() } returns labels
        val context = RuntimeEnvironment.getApplication()
        // These data-only tests do not start the activity/provider that normally restores it.
        com.nuvio.vpn.android.VpnPlaybackProtection::class.java.getDeclaredMethod("initialize", android.content.Context::class.java)
            .apply { isAccessible = true }.invoke(null, context)
        com.nuvio.vpn.android.VpnPlaybackProtection.setActiveUserProfile(1)
        File(context.filesDir, "livetv").deleteRecursively()
        context.deleteDatabase("livetv_guide2.db")
        database = EpgDatabase(context)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/two.m3u") {
                    secondRequested?.countDown()
                    check(releaseSecond?.await(15, TimeUnit.SECONDS) != false)
                }
                val body = bodies[request.path]?.invoke() ?: if (request.path == "/guide.xml") {
                    guideDownloads++
                    guide()
                } else playlist(if (request.path == "/one.m3u") 0 else 20)
                return MockResponse().setBody(body)
            }
        }
        server.start()
        sources = listOf("one", "two").map { PlaylistSource(it, it, server.url("/$it.m3u").toString(), useEmbeddedEpg = false) }
        guides = listOf(EpgSource("guide", "Guide", server.url("/guide.xml").toString()))
        coEvery { prefs.currentPlaylists() } answers { sources }
        coEvery { prefs.currentEpgSources() } answers { guides }
        coEvery { prefs.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24)
        every { prefs.userState } returns MutableStateFlow(LiveUserState())
        coEvery { prefs.currentHiddenEverywhere() } returns HiddenEverywhere(emptyList())
        coEvery { prefs.renamedChannelsChecked() } returns true
        coEvery { prefs.updatePlaylists(any()) } coAnswers { sources = firstArg<(List<PlaylistSource>) -> List<PlaylistSource>>().invoke(sources) }
        coEvery { prefs.updateEpgSources(any()) } coAnswers { guides = firstArg<(List<EpgSource>) -> List<EpgSource>>().invoke(guides) }
        repository = LiveTvRepository(context, prefs, database, mockk<StalkerGateway>(relaxed = true))
        owner = field("scope")
        queue = field("refreshQueue")
        LiveTvLoadReport.lines.value = emptyList()
        BackgroundWork.nuvioPlaying.value = false
        BackgroundWork.liveHold.value = false
    }

    @Test fun aGuideThatCannotBeReadAgainLeavesTheNextBestOneInUse() = runBlocking {
        val hour = 3_600_000L
        coEvery { prefs.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24, epgFutureDays = 4)
        fun serve(path: String, hoursAhead: Int, name: String) {
            bodies[path] = { "<tv>" + named(0..39) + (0..39).joinToString("") { show(it, fixtureNow - 60_000, fixtureNow + hoursAhead * hour, name) } + "</tv>" }
        }
        guides = listOf("first", "second").map { EpgSource(it, it, server.url("/$it.xml").toString()) }
        fun titles() = database.nowNext(fixtureNow).values.map { it.first().title }.toSet()
        // The first guide goes further ahead, so the second one's listings are only counted.
        serve("/first.xml", 72, "First guide"); serve("/second.xml", 40, "Second guide")
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(setOf("First guide"), titles())
        // Now the second one does, but storing its listings fails.
        serve("/first.xml", 6, "First guide")
        database.writableDatabase.execSQL("""CREATE TRIGGER reject BEFORE INSERT ON listings
            WHEN NEW.title = 'Second guide' BEGIN SELECT RAISE(ABORT, 'fixture insert failure'); END""")
        update(GuideRefreshRequest(forceIds = setOf("first")))
        assertEquals(setOf("First guide"), titles())
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    /** Two guides with every channel: the first one is used, so the second one's listings are only counted. */
    private suspend fun storeTwoGuides() {
        val hour = 3_600_000L
        coEvery { prefs.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24, epgFutureDays = 4)
        guides = listOf("first", "second").map { EpgSource(it, it, server.url("/$it.xml").toString()) }
        serveFirst(shortened = emptySet())
        bodies["/second.xml"] = { "<tv>" + named(0..39) + (0..39).joinToString("") { show(it, fixtureNow - 60_000, fixtureNow + 40 * hour, "Second guide") } + "</tv>" }
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(mapOf("First guide" to 40), titleCounts())
        LiveTvLoadReport.lines.value = emptyList()
    }
    /** The first guide goes further ahead than the second, except on the [shortened] channels. */
    private fun serveFirst(shortened: Set<Int>) {
        bodies["/first.xml"] = { "<tv>" + named(0..39) + (0..39).joinToString("") {
            show(it, fixtureNow - 60_000, fixtureNow + (if (it in shortened) 6 else 72) * 3_600_000L, "First guide")
        } + "</tv>" }
    }
    private fun titleCounts() = database.nowNext(fixtureNow).values.groupingBy { it.first().title }.eachCount()
    private fun timesReported(text: String) = LiveTvLoadReport.lines.value.count { text in it }
    private fun guideRows(source: String): Map<String, Long> = database.readableDatabase
        .rawQuery("SELECT xid, gid FROM guide_ch WHERE src = ? AND state IN (1,2)", arrayOf(source))
        .use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) } }

    @Test fun aPickThatWasOnlyCountedIsReadWithoutTheRest() = runBlocking {
        storeTwoGuides()
        val before = guideRows("second")
        serveFirst(shortened = setOf(0))
        update(GuideRefreshRequest(forceIds = setOf("first")))
        assertEquals(1, timesReported("Guide recovery: read 1 of 40 channels"))
        assertEquals(mapOf("First guide" to 39, "Second guide" to 1), titleCounts())
        val after = guideRows("second")
        assertEquals(before - "c0", after - "c0")
        assertNotEquals(before["c0"], after["c0"])
    }

    @Test fun aGuideOnlyAFewHoursLongerIsNotReadAgain() = runBlocking {
        storeTwoGuides()
        val before = guideRows("second")
        // 30 hours against the second guide's 40: a half-day line lies between them, but the
        // second guide is less than half a day longer, so the stored first guide stays in use.
        bodies["/first.xml"] = { "<tv>" + named(0..39) + (0..39).joinToString("") {
            show(it, fixtureNow - 60_000, fixtureNow + (if (it == 0) 30 else 72) * 3_600_000L, "First guide")
        } + "</tv>" }
        update(GuideRefreshRequest(forceIds = setOf("first")))
        assertEquals(0, LiveTvLoadReport.lines.value.count { "read again, " in it })
        assertEquals(mapOf("First guide" to 40), titleCounts())
        assertEquals(before, guideRows("second"))
    }

    @Test fun aFileThatChangedIsReadInFull() = runBlocking {
        storeTwoGuides()
        val file = File(RuntimeEnvironment.getApplication().filesDir, "livetv/epg/second.xml")
        assertTrue(file.isFile)
        // Saved after each guide is read, so this lands between the first read and the second one.
        coEvery { prefs.updateEpgSources(any()) } coAnswers {
            guides = firstArg<(List<EpgSource>) -> List<EpgSource>>().invoke(guides)
            file.setLastModified(file.lastModified() - 60_000)
        }
        serveFirst(shortened = setOf(0))
        update(GuideRefreshRequest(forceIds = setOf("first")))
        assertEquals(1, timesReported("Guide \"second\": read again, 1 channel(s)"))
        assertEquals(0, timesReported("Guide recovery: read "))
        assertEquals(1, LiveTvLoadReport.lines.value.count { Regex("Guide \"second\": read and stored in [0-9]") in it })
        assertEquals(mapOf("First guide" to 39, "Second guide" to 1), titleCounts())
    }

    @Suppress("UNCHECKED_CAST") private fun <T> field(name: String): T =
        LiveTvRepository::class.java.getDeclaredField(name).apply { isAccessible = true }.get(repository) as T

    /** While an update runs, a browse can bring new listings to a row that still shows the old ones. */
    @Test fun newListingsReplaceTheOnesOnScreenThatTheyOverlap() = runBlocking {
        val hour = 3_600_000L
        bodies["/guide.xml"] = {
            "<tv>" + named(0..39) + show(0, fixtureNow - 2 * hour, fixtureNow - hour, "Aired") +
                show(0, fixtureNow - 60_000, fixtureNow + 3 * hour, "Old listing") + "</tv>"
        }
        update(GuideRefreshRequest(forceEpg = true))
        val key = repository.channels.value.first { it.tvgId == "c0" }.key
        repository.ensureBrowseRange(fixtureNow - 3 * hour, fixtureNow + hour, listOf(key), rolling = false)!!.join()
        assertEquals(listOf("Aired", "Old listing"), repository.programs.value.getValue(key).map { it.title })
        // The new guide moves the show on now by half an hour.
        database.writableDatabase.execSQL(
            "UPDATE listings SET title = 'New listing', start = start - 1800000, stop = stop - 1800000 WHERE title = 'Old listing'")
        repository.ensureBrowseRange(fixtureNow - 3 * hour, fixtureNow + 5 * hour, listOf(key), rolling = false)!!.join()
        assertEquals(listOf("Aired", "New listing"), repository.programs.value.getValue(key).map { it.title })
    }

    @Test fun pastShowsMoveWithAChangedGuideTimeShift() = runBlocking {
        val hour = 3_600_000L
        val old = show(0, fixtureNow - 5 * hour, fixtureNow - 4 * hour, "Aired")
        val current = show(0, fixtureNow - 60_000, fixtureNow + 3 * hour, "Current")
        fun times(name: String) = database.channelRange(repository.channels.value.first { it.tvgId == "c0" }.key, 0, Long.MAX_VALUE)
            .filter { it.title == name }.map { Math.round((it.startMs - fixtureNow) / hour.toDouble()) }
        bodies["/guide.xml"] = { "<tv>" + named(0..39) + old + current + "</tv>" }
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(listOf(-5L), times("Aired"))
        // The same file, moved: listed once, at the new time.
        guides = guides.map { it.copy(shiftMinutes = 120) }
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(listOf(-3L), times("Aired"))
        // The provider's file no longer has it: carried over from the stored guide, and moved.
        bodies["/guide.xml"] = { "<tv>" + named(0..39) + current + "</tv>" }
        guides = guides.map { it.copy(shiftMinutes = 0) }
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(listOf(-5L), times("Aired"))
    }

    @After fun cleanup() {
        releaseSecond?.countDown()
        BackgroundWork.nuvioPlaying.value = false
        if (::owner.isInitialized) runBlocking { owner.coroutineContext[Job]!!.cancelAndJoin() }
        server.shutdown()
        if (::database.isInitialized) database.close()
        unmockkStatic("com.nuvio.tv.core.util.AppLocaleContextKt")
    }

    @Test fun assigningAGuideDoesNotWaitForPlaybackBehindAnAutomaticCheck() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        val key = repository.channels.value.first().key
        LiveTvLoadReport.lines.value = emptyList()
        BackgroundWork.nuvioPlaying.value = true
        val automatic = async(Dispatchers.Default) { update(GuideRefreshRequest(automatic = true, quiet = true)) }
        withTimeout(10_000) { LiveTvLoadReport.lines.first { lines -> lines.any { "Update check waiting" in it } } }
        repository.applyEpgChanges(mapOf(key to EpgAssignment.None))
        withTimeout(10_000) { LiveTvLoadReport.lines.first { lines -> lines.any { "Assign EPG: 1 channel(s) updated" in it } } }
        assertEquals(39, database.nowNext(fixtureNow).size)
        automatic.await()
    }

    private suspend fun update(request: GuideRefreshRequest) = withTimeout(25_000) { queue.submit(request) }
    @Test fun aChannelGivenADeletedGuideIsMatchedAutomaticallyAgain() = runBlocking {
        guides = guides + EpgSource("other", "Other guide", server.url("/guide.xml?other").toString())
        bodies["/guide.xml?other"] = { guide().replace(title, "Other listing") }
        update(GuideRefreshRequest(forceEpg = true))
        val key = repository.channels.value.first().key
        every { prefs.userState } returns MutableStateFlow(LiveUserState(epgOverrides = mapOf(key to EpgAssignment("other", "c3"))))
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals("Other listing", database.nowNext(fixtureNow).getValue(key).first().title)
        assertFalse(repository.guideIsGone("other"))
        guides = guides.filter { it.id != "other" }
        update(GuideRefreshRequest(download = false, rebuildChannels = true, quiet = true))
        assertTrue(repository.guideIsGone("other"))
        assertEquals(40, database.nowNext(fixtureNow).size)
        assertEquals(title, database.nowNext(fixtureNow).getValue(key).first().title)
    }

    /** A device with memory to spare, whatever the machine running the tests has. */
    private fun plentyOfMemory() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        org.robolectric.Shadows.shadowOf(manager).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply {
            totalMem = 4L shl 30; availMem = 2L shl 30; threshold = 100L shl 20; lowMemory = false
        })
        System.gc()
    }
    private fun reported(text: String) = LiveTvLoadReport.lines.value.any { text in it }

    private fun backgroundJob() = RuntimeEnvironment.getApplication()
        .getSystemService(android.app.job.JobScheduler::class.java).getPendingJob(GuideUpdateJob.ID)

    /** Runs a hand-started update, doing [during] while the guide downloads; returns the job seen then. */
    private fun jobDuringUpdate(during: () -> Unit = {}): Boolean {
        var held = false
        bodies["/guide.xml"] = {
            during()
            val until = System.currentTimeMillis() + 2_000
            while (backgroundJob() == null && System.currentTimeMillis() < until) Thread.sleep(20)
            held = backgroundJob() != null
            guide()
        }
        runBlocking { update(GuideRefreshRequest(forceEpg = true)) }
        return held
    }

    @Test fun anUpdateAsksToCarryOnWhenTheAppLeavesTheScreen() {
        BackgroundWork.appResumed.value = true
        try {
            assertTrue(jobDuringUpdate { BackgroundWork.appResumed.value = false })
            assertTrue(backgroundJob() == null, "given back when the update is over")
        } finally { BackgroundWork.appResumed.value = false }
    }

    @Test fun anUpdateOnScreenAsksForNothing() {
        BackgroundWork.appResumed.value = true
        try { assertFalse(jobDuringUpdate()) } finally { BackgroundWork.appResumed.value = false }
    }

    @Test fun anUpdateReadsAGuideWhileStoringItWhenThereIsRoom() = runBlocking {
        plentyOfMemory()
        update(GuideRefreshRequest(forceEpg = true))
        assertTrue(reported("Guide \"Guide\": read while storing"), LiveTvLoadReport.lines.value.joinToString("\n"))
        assertEquals(40, database.nowNext(fixtureNow).size)
        assertTrue(database.nowNext(fixtureNow).values.all { it.first().title == title })
    }

    @Test fun anUpdateKeepsToOneAtATimeWhileAChannelPlays() = runBlocking {
        plentyOfMemory()
        guides = guides + EpgSource("other", "Other guide", server.url("/guide.xml?other").toString())
        bodies["/guide.xml?other"] = { guide() }
        com.nuvio.tv.livetv.player.LiveWatching.sourceId = "one"
        try {
            update(GuideRefreshRequest(forceEpg = true))
        } finally {
            com.nuvio.tv.livetv.player.LiveWatching.sourceId = null
        }
        assertTrue(reported("Guide \"Guide\": read and stored in turn"))
        assertFalse(reported("read while storing"))
        assertFalse(reported("downloading two guides at once"))
        assertFalse(reported("\": read ahead"))
        assertTrue(reported("Guide \"Other guide\": not read ahead: something is playing"))
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun twoGuidesAreDownloadedTogetherWhenThereIsRoom() = runBlocking {
        plentyOfMemory()
        guides = guides + EpgSource("other", "Other guide", server.url("/guide.xml?other").toString())
        bodies["/guide.xml?other"] = { guide() }
        update(GuideRefreshRequest(forceEpg = true))
        assertTrue(reported("downloading two guides at once"))
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    private fun addSecondGuide() {
        guides = guides + EpgSource("other", "Other guide", server.url("/guide.xml?other").toString())
        bodies["/guide.xml?other"] = { guide() }
    }
    private fun aheadFiles() = File(RuntimeEnvironment.getApplication().cacheDir, "guide-ahead").listFiles().orEmpty().toList()

    @Test fun theNextGuideIsReadAheadWhenThereIsRoom() = runBlocking {
        plentyOfMemory()
        addSecondGuide()
        val left = File(RuntimeEnvironment.getApplication().cacheDir, "guide-ahead/next-left-by-a-crash")
        left.parentFile!!.mkdirs(); left.writeText("x")
        update(GuideRefreshRequest(forceEpg = true))
        assertTrue(reported("Guide \"Other guide\": read ahead"), LiveTvLoadReport.lines.value.joinToString("\n"))
        assertEquals(40, database.nowNext(fixtureNow).size)
        assertTrue(database.nowNext(fixtureNow).values.all { it.first().title == title })
        assertNotNull(database.sourceState("other"))
        assertEquals(emptyList<File>(), aheadFiles())
    }

    @Test fun whereStorageIsShortOldListingsGoBeforeTheNextGuide() = runBlocking {
        plentyOfMemory()
        addSecondGuide()
        repository.freeStorage = { 0L }
        update(GuideRefreshRequest(forceEpg = true))
        assertTrue(reported("storage is short, removing the old listings"), LiveTvLoadReport.lines.value.joinToString("\n"))
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun withStorageToSpareOldListingsWait() = runBlocking {
        plentyOfMemory()
        addSecondGuide()
        repository.freeStorage = { 100L shl 30 }
        update(GuideRefreshRequest(forceEpg = true))
        assertFalse(reported("storage is short"))
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun nothingIsReadAheadWhenMemoryIsLow() = runBlocking {
        plentyOfMemory()
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        org.robolectric.Shadows.shadowOf(manager).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply {
            totalMem = 4L shl 30; availMem = 100L shl 20; threshold = 100L shl 20; lowMemory = true
        })
        addSecondGuide()
        update(GuideRefreshRequest(forceEpg = true))
        assertFalse(reported("\": read ahead"))
        assertTrue(reported("Guide \"Other guide\": not read ahead: not enough free memory"))
        assertTrue(reported("Guide \"Other guide\": read and stored in turn"))
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun aFailureStoringAGuideReadAheadKeepsTheOtherAndLeavesNoFile() = runBlocking {
        plentyOfMemory()
        addSecondGuide()
        // Enough shows that storing fails while the file is still coming in, not only at the end.
        bodies["/guide.xml?other"] = {
            "<tv>" + named(0..39) + (0..39).joinToString("") { c ->
                (0..2).joinToString("") { h -> show(c, fixtureNow + h * 3_600_000L, fixtureNow + (h + 1) * 3_600_000L, "Rejected listing") }
            } + "</tv>"
        }
        database.writableDatabase.execSQL("""CREATE TRIGGER reject BEFORE INSERT ON listings
            WHEN NEW.title = 'Rejected listing' BEGIN SELECT RAISE(ABORT, 'fixture insert failure'); END""")
        update(GuideRefreshRequest(forceEpg = true))
        // Once from what was read ahead, then once more from the file itself.
        assertEquals(2, LiveTvLoadReport.lines.value.count { "Guide \"Other guide\" couldn't be read" in it },
            LiveTvLoadReport.lines.value.joinToString("\n"))
        assertEquals(40, database.nowNext(fixtureNow).size)
        assertTrue(database.nowNext(fixtureNow).values.all { it.first().title == title })
        assertEquals(emptyList<File>(), aheadFiles())
    }

    private fun matchingPasses() = LiveTvLoadReport.lines.value.count { "Guide update: final matching/storage took" in it }
    /** Both playlists name the same guide link as their own; the second one has a guide time shift. */
    private fun shareTheGuide(shiftMinutes: Int) {
        val link = server.url("/guide.xml")
        for ((path, first) in listOf("/one.m3u" to 0, "/two.m3u" to 20)) {
            bodies[path] = { playlist(first).replaceFirst("#EXTM3U", "#EXTM3U url-tvg=\"$link\"") }
        }
        guides = emptyList()
        sources = sources.map { it.copy(useEmbeddedEpg = true, guideShiftMinutes = if (it.id == "two") shiftMinutes else 0) }
    }

    @Test fun playlistsSharingABuiltInGuideEachKeepTheirOwnTimeShift() = runBlocking {
        shareTheGuide(shiftMinutes = 60)
        update(GuideRefreshRequest(forceEpg = true))
        fun starts() = repository.channels.value.groupBy({ it.sourceId }) { database.channelRange(it.key, 0, Long.MAX_VALUE).single().startMs / 1000 }
            .mapValues { it.value.toSet() }
        val start = (fixtureNow - 60_000) / 1000
        assertEquals(mapOf("one" to setOf(start), "two" to setOf(start + 3_600)), starts())
        shareTheGuide(shiftMinutes = 120)
        update(GuideRefreshRequest(download = false, rebuildChannels = true, quiet = true))
        assertEquals(mapOf("one" to setOf(start), "two" to setOf(start + 7_200)), starts())
    }

    @Test fun updatingTheSecondPlaylistOfASharedGuideDownloadsTheGuideToo() = runBlocking {
        shareTheGuide(shiftMinutes = 0)
        update(GuideRefreshRequest(forceEpg = true))
        val before = guideDownloads
        update(GuideRefreshRequest(forceIds = setOf("two")))
        assertEquals(before + 1, guideDownloads)
    }

    private fun playlist(offset: Int) = buildString {
        append("#EXTM3U\n")
        repeat(20) { val id = offset + it
            append("#EXTINF:-1 tvg-id=\"c$id\" group-title=\"Fixture\",Channel $id\n")
            append("http://stream.example.invalid/channel-$id.ts?token=$transport\n")
        }
    }
    private fun named(channels: Iterable<Int>) =
        channels.joinToString("") { "<channel id=\"c$it\"><display-name>Channel $it</display-name></channel>" }
    private fun show(channel: Int, start: Long, stop: Long, title: String): String {
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return "<programme channel=\"c$channel\" start=\"${fmt.format(Date(start))}\" stop=\"${fmt.format(Date(stop))}\"><title>$title</title></programme>"
    }
    private fun guide() = buildString {
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = fixtureNow
        append("<?xml version=\"1.0\"?><tv>")
        repeat(40) { append("<channel id=\"c$it\"><display-name>Channel $it</display-name></channel>") }
        repeat(40) { append("<programme channel=\"c$it\" start=\"${fmt.format(Date(now - 60_000))}\" stop=\"${fmt.format(Date(now + 3_600_000))}\"><title>$title</title></programme>") }
        append("</tv>")
    }

    @Test fun aGuideTimeShiftDoesNotCutOffShowsItMovesIntoTheHoursKept() = runBlocking {
        val hour = 3_600_000L
        coEvery { prefs.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24, epgPastHours = 1)
        guides = guides.map { it.copy(shiftMinutes = 180) }
        // Hours ago by the file's own times, on now once the guide's shift is added.
        bodies["/guide.xml"] = { "<tv>" + named(0..39) + (0..39).joinToString("") { show(it, fixtureNow - 3 * hour - 60_000, fixtureNow - 2 * hour, "Moved show") } + "</tv>" }
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun changesDuringDownloadsAreIncludedBeforeOneFinalPublication() = runBlocking {
        secondRequested = CountDownLatch(1); releaseSecond = CountDownLatch(1)
        val first = async(Dispatchers.Default) { update(GuideRefreshRequest(forcePlaylists = true)) }
        assertTrue(secondRequested!!.await(10, TimeUnit.SECONDS))
        val second = async(start = CoroutineStart.UNDISPATCHED) { update(GuideRefreshRequest(forceEpg = true)) }
        releaseSecond!!.countDown()
        first.await(); second.await()
        assertEquals(1, matchingPasses())
        assertEquals(40, repository.channels.value.size)
        assertEquals(40, repository.autoMatches.value.size)
        assertEquals(40, database.nowNext(System.currentTimeMillis()).size)
        assertTrue(guideDownloads >= 1)
    }

    @Test fun channelsListedJustBeforeTheirOwnShowsAllGetListings() = runBlocking {
        bodies["/guide.xml"] = {
            "<tv>" + (0..39).joinToString("") { named(listOf(it)) + show(it, fixtureNow - 60_000, fixtureNow + 3_600_000, title) } + "</tv>"
        }
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(40, database.nowNext(fixtureNow).size)
        // The stored copy is recognised as complete, so an unchanged file isn't read again.
        LiveTvLoadReport.lines.value = emptyList()
        update(GuideRefreshRequest(forceEpg = true, forceGuideRead = false))
        assertTrue(LiveTvLoadReport.lines.value.any { "1 of 1 guide files used as stored, 0 read" in it })
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun changedPlaybackLinksDoNotRebuildAnOtherwiseUnchangedGuide() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        val before = database.revision()
        LiveTvLoadReport.lines.value = emptyList()
        transport = "new-token"
        update(GuideRefreshRequest(forceIds = setOf("one", "two", "guide")))
        assertTrue(repository.channels.value.all { "token=new-token" in it.url })
        assertEquals(0, matchingPasses())
        assertEquals(before, database.revision())
        assertEquals(40, database.nowNext(System.currentTimeMillis()).size)
    }

    @Test fun anUnchangedGuideIsReadAgainForItsLaterDays() = runBlocking {
        val hour = 3_600_000L
        coEvery { prefs.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24, epgFutureDays = 1)
        bodies["/guide.xml"] = {
            "<tv>" + named(0..39) + (0..39).joinToString("") { c ->
                (0..71).joinToString("") { h -> show(c, fixtureNow + h * hour, fixtureNow + (h + 1) * hour, title) }
            } + "</tv>"
        }
        update(GuideRefreshRequest(forceEpg = true))
        // As if it had been read 21 hours ago; the file on the device stays the same.
        database.writableDatabase.execSQL("UPDATE guide_src SET made = made - ${21 * hour}")
        database.writableDatabase.execSQL("DELETE FROM listings WHERE start > ${fixtureNow + 4 * hour}")
        LiveTvLoadReport.lines.value = emptyList()
        update(GuideRefreshRequest(automatic = true, quiet = true))
        assertEquals(1, matchingPasses())
        val key = repository.channels.value.first().key
        assertTrue(database.channelRange(key, fixtureNow + 20 * hour, fixtureNow + 21 * hour).isNotEmpty())
        update(GuideRefreshRequest(automatic = true, quiet = true))
        assertEquals(1, matchingPasses())
    }

    @Test fun updateNowDownloadsButReusesCurrentListingsUntilContentChanges() = runBlocking {
        val updateNow = GuideRefreshRequest(forcePlaylists = true, forceEpg = true, forceGuideRead = false)
        update(updateNow)
        val before = guideDownloads
        LiveTvLoadReport.lines.value = emptyList()
        update(updateNow)
        assertEquals(before + 1, guideDownloads)
        assertTrue(LiveTvLoadReport.lines.value.any { "1 of 1 guide files used as stored, 0 read" in it })
        assertEquals(40, database.nowNext(fixtureNow).size)
        title = "Updated programme"
        update(updateNow)
        val shows = database.nowNext(fixtureNow).values.flatten()
        assertEquals(40, shows.size)
        assertTrue(shows.all { it.title == title })
    }

    @Test fun aGuideLeftOutForMemoryIsTriedAgainAfterARestart() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        suspend fun startUp() {
            val load = LiveTvRepository::class.java.getDeclaredMethod("loadFromCache", kotlin.coroutines.Continuation::class.java).apply { isAccessible = true }
            kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { load.invoke(repository, it) }
        }
        startUp()
        assertNull(field<Job?>("skippedGuideRetry"))
        // What an earlier run of the app that ran short of memory leaves behind.
        File(RuntimeEnvironment.getApplication().filesDir, "livetv/guide_left_out").writeText("")
        startUp()
        assertTrue(field<Job?>("skippedGuideRetry")?.isActive == true)
    }

    @Test fun explicitRepairStillParsesUnchangedGuideAndCachedRebuildDoesNotDownload() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        val before = guideDownloads
        LiveTvLoadReport.lines.value = emptyList()
        update(GuideRefreshRequest(download = false, rebuildChannels = true, quiet = true))
        assertEquals(before, guideDownloads)
        assertEquals(0, matchingPasses())
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(before + 1, guideDownloads)
        assertEquals(1, matchingPasses())
        assertTrue(LiveTvLoadReport.lines.value.any { "0 of 1 guide files used as stored, 1 read" in it })
    }
    @Test fun aSmallerGuideAtANewLinkIsUsedStraightAway() = runBlocking {
        for ((path, first) in listOf("/one.m3u" to 0, "/two.m3u" to 30)) bodies[path] = {
            "#EXTM3U\n" + (first until first + 30).joinToString("") {
                "#EXTINF:-1 tvg-id=\"c$it\" group-title=\"Fixture\",Channel $it\nhttp://stream.example.invalid/channel-$it.ts\n"
            }
        }
        fun serve(path: String, withShows: Int, name: String) {
            bodies[path] = {
                "<tv>" + named(0..59) + (0 until withShows).joinToString("") { show(it, fixtureNow - 60_000, fixtureNow + 3_600_000, name) } + "</tv>"
            }
        }
        serve("/guide.xml", 60, "Old link")
        serve("/small.xml", 5, "New link")
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(60, database.nowNext(fixtureNow).size)
        coEvery { prefs.updateEpgSources(any()) } answers {
            guides = firstArg<(List<EpgSource>) -> List<EpgSource>>()(guides)
        }
        repository.updateEpg(guides.single().copy(url = server.url("/small.xml").toString()))
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(setOf("New link"), database.nowNext(fixtureNow).values.map { it.first().title }.toSet())
    }

    @Test fun aGuideFileStillBeingFilledInDoesNotReplaceTheStoredListings() = runBlocking {
        for ((path, first) in listOf("/one.m3u" to 0, "/two.m3u" to 30)) bodies[path] = {
            "#EXTM3U\n" + (first until first + 30).joinToString("") {
                "#EXTINF:-1 tvg-id=\"c$it\" group-title=\"Fixture\",Channel $it\nhttp://stream.example.invalid/channel-$it.ts\n"
            }
        }
        fun serve(withShows: Int, name: String) {
            bodies["/guide.xml"] = {
                "<tv>" + named(0..59) + (0 until withShows).joinToString("") { show(it, fixtureNow - 60_000, fixtureNow + 3_600_000, name) } + "</tv>"
            }
        }
        fun titles() = database.nowNext(fixtureNow).mapValues { (_, shows) -> shows.single().title }
        serve(60, "Full guide")
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(60, titles().size)
        for (download in 1..2) {
            serve(5, "Part $download")
            update(GuideRefreshRequest(forceEpg = true))
            // The same file again isn't another download.
            update(GuideRefreshRequest(forceEpg = true))
            assertEquals(60, titles().size)
            assertEquals(setOf("Full guide"), titles().values.toSet())
        }
        // A guide that really did shrink is taken on the third download in a row.
        serve(5, "Part 3")
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(5, titles().size)
        assertEquals(setOf("Part 3"), titles().values.toSet())
    }

    @Test fun oldGuideRemainsAvailableUntilUpdatedFilesAreMatched() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        title = "Updated programme"
        secondRequested = CountDownLatch(1); releaseSecond = CountDownLatch(1)
        val updating = async(Dispatchers.Default) { update(GuideRefreshRequest(forcePlaylists = true, forceEpg = true)) }
        assertTrue(secondRequested!!.await(10, TimeUnit.SECONDS))
        assertTrue(database.nowNext(fixtureNow).values.flatten().all { it.title == "Fixture programme" })
        releaseSecond!!.countDown(); updating.await()
        val now = database.nowNext(fixtureNow).values.flatten()
        assertEquals(40, now.size)
        assertTrue(now.all { it.title == "Updated programme" })
    }

    @Test fun aGuidePickedForAnotherProfilesCopyIsKeptForIt() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        // Copies belong to a profile, guide picks to all of them: the profile in use has no such copy.
        val copy = ChannelPlacement.keyFor(repository.channels.value.first().key, "custom:other-profile")
        every { prefs.userState } returns MutableStateFlow(LiveUserState(epgOverrides = mapOf(copy to EpgAssignment("guide", "c7"))))
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(41, database.nowNext(fixtureNow).size)
        assertTrue(database.channelRange(copy, fixtureNow, fixtureNow + 1).isNotEmpty())
    }

    @Test fun aCopySetToAutomaticIsMatchedWhileItsOriginalStaysUnassigned() = runBlocking {
        update(GuideRefreshRequest(forceEpg = true))
        val key = repository.channels.value.first().key
        val copy = ChannelPlacement.keyFor(key, "custom:mine")
        every { prefs.userState } returns MutableStateFlow(LiveUserState(
            epgOverrides = mapOf(key to EpgAssignment.None, copy to EpgAssignment.Automatic)))
        fun check() {
            val now = database.nowNext(fixtureNow)
            assertTrue(now[key].isNullOrEmpty())
            assertEquals(title, now.getValue(copy).first().title)
        }
        // Straight after the pick, then again after a full update.
        LiveTvLoadReport.lines.value = emptyList()
        repository.applyEpgChanges(mapOf(key to EpgAssignment.None, copy to EpgAssignment.Automatic))
        withTimeout(10_000) { LiveTvLoadReport.lines.first { lines -> lines.any { "Assign EPG: 2 channel(s) updated" in it } } }
        check()
        update(GuideRefreshRequest(forceEpg = true))
        check()
    }

    @Test fun manualUpdateWakesAutomaticCheckWaitingBehindPlayback() = runBlocking {
        BackgroundWork.nuvioPlaying.value = true
        val automatic = async(Dispatchers.Default) { update(GuideRefreshRequest(automatic = true, quiet = true)) }
        withTimeout(10_000) { LiveTvLoadReport.lines.first { lines -> lines.any { "Update check waiting" in it } } }
        repository.refreshEpgOnly()
        automatic.await()
        assertEquals(1, matchingPasses())
        assertEquals(40, database.nowNext(fixtureNow).size)
    }

    @Test fun moreChannelsFromAnUnchangedGuideAreReadWithoutTheRest() = runBlocking {
        val both = sources
        sources = both.take(1)
        update(GuideRefreshRequest(forceEpg = true))
        assertEquals(20, database.nowNext(fixtureNow).size)
        val before = guideRows("guide")
        LiveTvLoadReport.lines.value = emptyList()
        // A second playlist uses 20 more of the guide's channels. The guide file is the same.
        sources = both
        update(GuideRefreshRequest(forcePlaylists = true))
        assertEquals(40, database.nowNext(fixtureNow).size)
        assertEquals(1, LiveTvLoadReport.lines.value.count { "file unchanged, read only the 20 more" in it })
        assertEquals(0, LiveTvLoadReport.lines.value.count { Regex("Guide \"Guide\": read and stored in [0-9]") in it })
        // The first 20 guide channels were left as they were stored.
        val after = guideRows("guide")
        assertEquals(before.filterKeys { it.removePrefix("c").toInt() < 20 }, after.filterKeys { it.removePrefix("c").toInt() < 20 })
    }
}
