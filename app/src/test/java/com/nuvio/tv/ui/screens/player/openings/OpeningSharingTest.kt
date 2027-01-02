package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.ui.screens.player.openings.OpeningOutbox.Answer
import com.nuvio.tv.ui.screens.player.openings.OpeningOutbox.Answer.ACCEPTED
import com.nuvio.tv.ui.screens.player.openings.OpeningOutbox.Answer.NOT_NOW
import com.nuvio.tv.ui.screens.player.openings.OpeningOutbox.Answer.REFUSED
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpeningSharingTest {
    @get:Rule val folder = TemporaryFolder()

    private val opening = OpeningContribution.Times(100.0, 190.0, "sound")
    private val ending = OpeningContribution.Times(1300.0, 1390.0, "chapters")
    private val finding = OpeningContribution(
        app = "Test", show = "tt1", season = 1, episode = 2, ids = mapOf("imdb" to "tt1"), title = "Show",
        size = 1000, duration = 1440.0, nameHash = "abc", opening = opening, ending = ending,
    )

    private fun shared(vararg files: SharedOpenings.File, songs: Int = 0) =
        SharedOpenings(files.toList(), List(songs) { SharedOpenings.Learned(1, SharedOpenings.song(it + 1, 90.0, "AQ==")) })

    private fun file(size: Long? = 1000, duration: Double = 1440.0, names: List<String>? = null, opening: HeardOpening? = null, ending: HeardOpening? = null) =
        SharedOpenings.File(1, 2, size, duration, names, opening, ending)

    // The database

    @Test
    fun `the same size and length is the same file, or the same name and length`() {
        val shared = shared(file(names = listOf("abc")))
        assertNotNull(shared.file(1, 2, 1000, 1440.4, null))
        assertNotNull(shared.file(1, 2, 990, 1440.4, "abc"))
        assertNull(shared.file(1, 2, 990, 1440.4, null))
        assertNull("another cut", shared.file(1, 2, 1000, 1442.0, "abc"))
        assertNull("another episode", shared.file(1, 3, 1000, 1440.0, "abc"))
        assertNull(shared.file(1, 2, 1000, 0.0, "abc"))
        assertNull(shared(file(size = null)).file(1, 2, null, 1440.0, null))
    }

    @Test
    fun `a name says nothing when many files have it`() {
        assertNull(SharedOpenings.nameHash("video.mkv"))
        assertNull(SharedOpenings.nameHash(null))
        assertEquals(SharedOpenings.nameHash("Some Show S01E02.mkv"), SharedOpenings.nameHash(" Some Show S01E02.mkv "))
        assertEquals(64, SharedOpenings.nameHash("Some Show S01E02.mkv")!!.length)
    }

    @Test
    fun `which episodes a song plays in`() {
        for (always in listOf(null, "", " ")) assertTrue(AnimeSongs.plays(always, 5))
        assertTrue(AnimeSongs.plays("1-", 500))
        assertTrue(AnimeSongs.plays("1-3, 5-6", 5))
        assertFalse(AnimeSongs.plays("1-3, 5-6", 4))
        assertTrue(AnimeSongs.plays("7", 7))
        assertFalse(AnimeSongs.plays("7", 8))
        assertFalse(AnimeSongs.plays("x", 1))
    }

    @Test
    fun `an anime's songs are read from the database`() {
        fun theme(type: String, episodes: String, sound: Int, group: String = "null") =
            """{"type":"$type","group":$group,"entries":[{"episodes":"$episodes","videos":{"nodes":[{"audio":null},{"audio":{"id":$sound}}]}}]}"""
        val themes = listOf(theme("OP", "2-12", 1), theme("OP", "13-", 2), theme("ED", "1-", 3), theme("OP", "1-", 4, """{"name":"English"}"""), theme("OP", "1-", 9))
        val sounds = (1..4).joinToString(",") { """"$it":{"seconds":${80 + it},"signature":"AQ=="}""" }
        val songs = OpeningJson.decodeFromString<AnimeSongs>("""{"format":1,"anime":{"name":"x","themes":[${themes.joinToString(",")}]},"sounds":{$sounds}}""")
        assertEquals("the first episode often has the second one's", listOf(81.0), songs.openings(1).filterNot { it.isOfOtherEpisodes }.map { it.seconds })
        assertEquals("its own goes first", listOf(82.0 to false, 81.0 to true), songs.openings(13).map { it.seconds to it.isOfOtherEpisodes })
        assertEquals("the opening may be the ending", listOf(83.0, 81.0, 82.0), songs.endings(1).map { it.seconds })
        assertTrue(songs.openings(13).all { it.isCertain && it.hasWholeOpening })
    }

    /** Some add-ons number an anime's second half from one, or are an episode off. */
    @Test
    fun `the nearest songs of other episodes are tried too`() {
        assertEquals(listOf(0, 3, 2, 0), listOf("1-", "8-12", "1-3, 9", null).map { AnimeSongs.distance(it, 5) })
        val entries = (0 until 7).map { AnimeSongs.Theme("OP", entries = listOf(AnimeSongs.Entry("${it * 10 + 1}-${it * 10 + 10}", AnimeSongs.Videos(listOf(AnimeSongs.Video(AnimeSongs.Audio(it))))))) }
        val songs = AnimeSongs(AnimeSongs.Anime(entries), (0 until 7).associate { "$it" to AnimeSongs.Sound(80.0 + it, "AQ==") })
        assertEquals(listOf(83.0, 84.0, 82.0, 85.0, 81.0), songs.openings(36).map { it.seconds })
        assertEquals(1, songs.openings(36).count { !it.isOfOtherEpisodes })
        assertTrue("without one of its own there is no ending to know", songs.endings(36).isEmpty())
    }

    @Test
    fun `a recap's sound is asked for only where there is one`() = runBlocking {
        val asked = mutableListOf<String>()
        val database = OpeningDatabase(folder.root) { path ->
            asked += path
            when (path) {
                "data/shared/tt1.json" -> """{"format":1,"files":[{"season":1,"episode":2,"size":1000,"duration":1440.0,"recap":{"start":0,"end":60}}],"openings":[],"recaps":[{"season":1,"episode":2,"language":"en"}]}"""
                "data/recaps/shared/tt1-1-2.json" -> """{"format":1,"sounds":[{"sound":{"episode":2,"pieces":[{"start":0,"duration":60,"signature":"AQ=="}],"opening":{"start":0,"end":60}},"language":"en"}]}"""
                else -> null
            }
        }
        assertTrue(database.recaps("tt1", 1, 3).isEmpty())
        assertFalse(asked.any { "recaps" in it })
        assertEquals(HeardOpening(0.0, 60.0), database.recaps("tt1", 1, 2).single().opening)
        assertEquals(HeardOpening(0.0, 60.0), database.shared("tt1", SharedOpenings.Kind.ACCOUNTS)!!.file(1, 2, 1000, 1440.0, null)?.recap)
    }

    /** What Nuvio for Apple TV writes there is read too. */
    @Test
    fun `an Apple TV's file is read`() = runBlocking {
        val text = """{"format":2,"show":"tt1","ids":{"imdb":"tt1"},"files":[{"season":1,"episode":2,"size":1000,"duration":1440.02,
            "opening":{"start":100.5,"end":190.5,"votes":2}}],"openings":[{"season":1,"sound":{"episode":2,"pieces":[{"start":60,"duration":60,"signature":"AQ=="},{"start":120,"duration":71.5,"signature":"AQ=="}],
            "opening":{"start":100.5,"end":190.5}},"language":"jpn"}]}"""
        val asked = mutableListOf<String>()
        val database = OpeningDatabase(folder.root) { path -> asked += path; text.takeIf { path == "data/shared/tt1.json" } }
        val shared = database.shared("tt1", SharedOpenings.Kind.ACCOUNTS)!!
        assertEquals(HeardOpening(100.5, 190.5), shared.file(1, 2, 1000, 1440.0, null)?.opening)
        assertEquals(listOf(2), database.sounds("tt1", 1).map { it.episode })
        assertTrue(database.sounds("tt1", 1).single().let { it.isCertain && it.hasWholeOpening })
        assertTrue(database.sounds("tt1", 2).isEmpty())
        assertEquals(listOf("data/shared/tt1.json", "data/shared/tt1.json", "data/anonymous/tt1.json").distinct(), asked.distinct())
    }

    /** Those in the other format stay for those who can read no other, and the same ones are there in this app's. */
    @Test
    fun `this app's own fingerprints go before the same ones of ShazamKit`() = runBlocking {
        fun learned(episode: Int, signature: String) =
            """{"season":1,"sound":{"episode":$episode,"pieces":[{"start":60,"duration":131.5,"signature":"$signature"}],"opening":{"start":100.5,"end":190.5}}}"""
        val both = """{"files":[],"openings":[${learned(2, "AQ==")}],"prints":[${learned(2, "Ag==")},${learned(3, "Aw==")}]}"""
        val sounds = OpeningDatabase(folder.root) { path -> both.takeIf { path == "data/shared/tt1.json" } }.sounds("tt1", 1)
        assertEquals(listOf(2 to "Ag==", 3 to "Aw=="), sounds.map { it.episode to it.pieces.single().signature })
        val withSound = finding.copy(learned = SharedOpenings.song(1, 90.0, "AQ=="), ending = null)
        val many = shared(songs = 4).openings
        assertEquals("nobody has it in this format", withSound, withSound.adding(SharedOpenings(openings = many, prints = emptyList()), null))
        assertNull(withSound.adding(SharedOpenings(prints = many), null)?.learned)
    }

    @Test
    fun `a day passes before a file is asked for again, and an old one is better than none`() = runBlocking {
        var asked = 0
        var isOffline = false
        val database = OpeningDatabase(folder.root) {
            asked++
            if (isOffline) throw IOException("offline")
            """{"mal":{},"anilist":{"5":7},"kitsu":{"6":7}}"""
        }
        assertEquals(7, database.malId("anilist", "5"))
        assertEquals(mapOf("anilist" to "5", "kitsu" to "6"), database.idsElsewhere(7))
        assertNull(database.malId("anidb", "5"))
        assertEquals(1, asked)
        isOffline = true
        folder.root.listFiles()!!.single().setLastModified(System.currentTimeMillis() - 30L * 24 * 3_600_000)
        assertEquals(7, database.malId("anilist", "5"))
        assertEquals(2, asked)
        assertNull("nothing is known, and that isn't kept", database.shared("tt2", SharedOpenings.Kind.ACCOUNTS))
        assertEquals(1, folder.root.listFiles()!!.size)
    }

    // What is sent

    @Test
    fun `only what the database hasn't got is sent`() {
        assertEquals(finding, finding.adding(null, null))
        val known = shared(file(opening = HeardOpening(100.4, 190.0)))
        assertEquals(finding.copy(opening = null), finding.adding(known, null))
        assertEquals(finding.copy(opening = null), finding.adding(null, known))
        assertNull(finding.adding(known, shared(file(ending = HeardOpening(1300.0, 1390.0)))))
        assertEquals("another time is told", finding, finding.adding(shared(file(opening = HeardOpening(110.0, 200.0))), null))
        // A fingerprint goes with the opening's times, as long as the season has too few.
        val withSound = finding.copy(learned = SharedOpenings.song(1, 90.0, "AQ=="), ending = null)
        assertEquals(withSound, withSound.adding(known, null))
        assertNull(withSound.adding(known.copy(openings = shared(songs = 4).openings), null))
        val recap = OpeningContribution.Times(0.0, 60.0, "chapters")
        val withRecap = finding.copy(recap = recap, recapSound = SharedOpenings.song(2, 60.0, "AQ=="), audioLanguage = "en")
        val knowsRecap = SharedOpenings(listOf(file().copy(recap = HeardOpening(0.5, 60.0))), recaps = listOf(SharedOpenings.Recap(1, 2, "en")))
        assertEquals(finding.copy(audioLanguage = "en"), withRecap.adding(knowsRecap, null))
        assertEquals("another dub sounds different", withRecap.copy(recap = null, audioLanguage = "ja"), withRecap.copy(audioLanguage = "ja").adding(knowsRecap, null))
    }

    /** Together the two fingerprints can be more than the inbox takes. */
    @Test
    fun `a recap's sound is sent by itself`() {
        val outbox = OpeningOutbox(folder.root)
        val whole = finding.copy(recap = OpeningContribution.Times(0.0, 60.0, "chapters"), recapSound = SharedOpenings.song(2, 60.0, "AQ=="))
        outbox.add(whole)
        val sent = outbox.sent().map { Json.parseToJsonElement(it).jsonObject.keys }.sortedBy { it.size }
        assertEquals(2, sent.size)
        assertTrue("recapSound" in sent[0] && sent[0].none { it in setOf("opening", "ending", "recap") })
        assertTrue("recapSound" !in sent[1] && sent[1].containsAll(listOf("opening", "ending", "recap")))
        outbox.add(whole)
        assertTrue("already told", outbox.sent().isEmpty())
        assertNull("too long for a recap", OpeningContribution.times(SkipInterval(0.0, 400.0, "recap", "chapters"), 1440.0))
    }

    @Test
    fun `only times measured on the file are told`() {
        fun times(provider: String, start: Double = 100.0, end: Double = 190.004) = OpeningContribution.times(SkipInterval(start, end, "intro", provider), 1440.0)
        assertEquals(opening, times("sound"))
        assertNotNull(times("chapters"))
        for (provider in listOf("introdb", "aniskip", OpeningRules.UNSURE, OpeningRules.KEPT, OpeningRules.SHARED, OpeningRules.ANONYMOUS)) assertNull(provider, times(provider))
        assertNull("too short", times("sound", end = 103.0))
        assertNull(OpeningContribution.times(null, 1440.0))
    }

    @Test
    fun `times without a way to tell the file say nothing`() {
        assertTrue(finding.copy(size = null, nameHash = null).isEmpty)
        assertTrue(finding.copy(opening = null, ending = null).isEmpty)
        assertFalse(finding.copy(size = null).isEmpty)
    }

    private fun OpeningOutbox.sent(answer: (String) -> Answer = { ACCEPTED }): List<String> = runBlocking {
        val sent = mutableListOf<String>()
        flush { text -> answer(text).also { sent += text } }
        sent
    }

    /** The inbox wants all of the format's fields, and nothing about the viewer is among them. */
    @Test
    fun `what a finding says`() {
        val outbox = OpeningOutbox(folder.root)
        outbox.add(finding)
        val told = Json.parseToJsonElement(outbox.sent().single()).jsonObject
        assertEquals(setOf("format", "app", "platform", "show", "season", "episode", "ids", "title", "size", "duration", "nameHash", "opening", "ending", "themes"), told.keys)
        assertEquals("1", told.getValue("format").jsonPrimitive.content)
        assertEquals("android", told.getValue("platform").jsonPrimitive.content)
        assertTrue(told.getValue("themes").jsonArray.isEmpty())
        assertEquals(setOf("start", "end", "source"), told.getValue("opening").jsonObject.keys)
    }

    @Test
    fun `a finding waits until it can be sent and is sent once`() {
        val outbox = OpeningOutbox(folder.root)
        outbox.add(finding)
        outbox.add(finding.copy(episode = 3))
        assertEquals("the first one that has to wait ends it", 1, outbox.sent { NOT_NOW }.size)
        assertEquals(2, outbox.sent().size)
        assertTrue(outbox.sent().isEmpty())
        outbox.add(finding)
        assertTrue("already told", outbox.sent().isEmpty())
        outbox.add(finding.copy(opening = opening.copy(start = 130.0)))
        assertEquals("another time for the same file", 1, outbox.sent { REFUSED }.size)
        assertTrue("it never will be taken", outbox.sent().isEmpty())
        assertNotEquals(finding.key, finding.copy(size = 2).key)
    }

    /** Version 1.2.1 sent another fingerprint, which the database couldn't take. */
    @Test
    fun `the opening's sound is sent for a file whose times were told before`() {
        val outbox = OpeningOutbox(folder.root)
        fun key(what: String) = sha256("tt1:1:2:1000:1440:$what").take(24)
        assertEquals(key("opening20,ending260"), finding.key)
        java.io.File(folder.root, "sent").writeText(listOf("opening20", "opening20,sound", "opening20,ending260,sound").joinToString("\n", transform = ::key))
        outbox.add(finding.onlyOpening)
        assertTrue("these times were told", outbox.sent().isEmpty())
        outbox.add(finding.onlyOpening.copy(learned = SharedOpenings.song(2, 90.0, "AQ==")))
        assertEquals(1, outbox.sent().size)
    }

    @Test
    fun `what two episodes told waits for a third one`() {
        val outbox = OpeningOutbox(folder.root)
        outbox.hold(finding.copy(episode = 1), "tt1", 1, 1, listOf(1, 2))
        outbox.hold(finding.copy(episode = 2), "tt1", 1, 2, listOf(1, 2))
        outbox.hold(finding.copy(episode = 5), "tt1", 1, 5, listOf(4, 5))
        assertTrue(outbox.sent().isEmpty())
        outbox.drop("tt1", 1, 2)
        assertTrue(outbox.release("tt1", 2, setOf(1, 2, 3)).isEmpty())
        assertEquals(listOf(1), outbox.release("tt1", 1, setOf(1, 2, 3)).map { it.episode })
        assertTrue(outbox.release("tt1", 1, setOf(1, 2, 3)).isEmpty())
    }

    @Test
    fun `a file's times are kept and put right`() {
        val files = OpeningFiles(folder.root)
        files.keep(file(names = listOf("abc"), opening = HeardOpening(100.0, 190.0)), "tt1")
        files.keep(file(ending = HeardOpening(1300.0, 1390.0)), "tt1")
        assertEquals(file(names = listOf("abc"), opening = HeardOpening(100.0, 190.0), ending = HeardOpening(1300.0, 1390.0)), files.of("tt1").files.single())
        files.keep(file(opening = HeardOpening(120.0, 210.0)), "tt1")
        assertEquals(120.0, files.of("tt1").files.single().opening!!.start, 0.0)
        assertTrue(files.of("tt2").files.isEmpty())
    }

    /** It is no voice about the right time: that is only told where somebody else's is there and nothing takes its place. */
    @Test
    fun `what doesn't fit is told`() {
        val refusal = OpeningContribution.Refusal("opening", 100.0, 190.0, "shared-anonymous", at = 101.0, engine = "ExoPlayer")
        val said = finding.copy(opening = null, ending = null, wrong = listOf("opening"), refused = listOf(refusal))
        assertFalse(said.isEmpty)
        assertEquals(said, said.adding(shared(file(opening = HeardOpening(100.0, 190.0))), null))
        val put = said.adding(shared(file()), null)!!
        assertNull("the database has none any more", put.wrong)
        assertEquals(listOf(refusal), put.refused)
        assertTrue("without a way to tell the file", said.copy(size = null, nameHash = null).isEmpty)
        assertNotEquals(said.key, said.copy(refused = listOf(refusal.copy(start = 300.0))).key)
        assertEquals("with the recap's sound it goes only once", listOf(said.refused, null), said.copy(recapSound = heardEpisode(2)).parts.map { it.refused })

        val box = OpeningOutbox(folder.root)
        box.add(said)
        val sent = Json.parseToJsonElement(box.sent().single()).jsonObject
        assertEquals("android", sent["platform"]!!.jsonPrimitive.content)
        assertEquals(listOf("opening"), sent["wrong"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("ExoPlayer", sent["refused"]!!.jsonArray.single().jsonObject["engine"]!!.jsonPrimitive.content)
    }

    @Test
    fun `what didn't fit a file is remembered with it`() {
        val wrong = HeardOpening(100.0, 190.0)
        val all = shared(file(opening = wrong, ending = HeardOpening(1300.0, 1390.0))).keeping(file().copy(wrongOpenings = listOf(wrong)), 10)
        val kept = all.files.single()
        assertNull(kept.opening)
        assertEquals(HeardOpening(1300.0, 1390.0), kept.ending)
        val better = all.keeping(file(opening = HeardOpening(300.0, 390.0)), 10).files.single()
        assertEquals(HeardOpening(300.0, 390.0), better.opening)
        assertEquals(listOf(wrong), better.wrongOpenings)
    }
}
