/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.core.webhook

import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.ui.screens.player.PlayerChapter
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class PlaybackEventsTest {
    private val log = mutableListOf<PlaybackEvent>()
    private val events = PlaybackEvents { log.add(it) }
    private val on = WebhookOptions(enabled = true)
    private val movie = PlayingItem(MediaKind.MOVIE, "secret-provider-id", "Dune: Part Two")
    private val first = PlayingItem(MediaKind.EPISODE, "1", "Pilot", "Example", 1, 1)
    private val second = first.copy(key = "2", episode = 2)
    private val channel = PlayingItem(MediaKind.LIVE, "live-id", "Sports")
    private fun start(item: PlayingItem = movie, options: WebhookOptions = on) =
        events.update(options, item, true, false)
    private fun checkEvents(vararg names: String) = assertEquals(names.toList(), log.map { it.event })

    @Test fun disabledByDefaultAndExcludedItemsSendNothing() {
        start(movie, WebhookOptions())
        start(movie, on.copy(movies = false))
        start(first, on.copy(episodes = false))
        start(channel)
        events.pause()
        events.stop()
        checkEvents()
    }

    @Test fun bufferingDoesNotPauseAndStoppingTwiceOnlySendsOnce() {
        events.update(on, movie, false, false)
        start()
        repeat(4) {
            events.update(on, movie, false, false)
            start()
        }
        events.pause()
        events.update(on, movie, false, true)
        start()
        events.stop()
        events.stop()
        checkEvents("playback_started", "playback_paused", "playback_resumed", "playback_stopped")
    }

    @Test fun movieCompletionDoesNotAlsoStop() {
        start()
        events.finish(true)
        events.stop()
        checkEvents("playback_started", "playback_finished")
    }

    @Test fun autoplaySkipsIntermediateEndAndFailedHandoffStillFinishes() {
        start(first)
        events.finish(true)
        assertTrue(events.waitingForEpisode)
        events.pause()
        start(second)
        assertFalse(events.waitingForEpisode)
        events.finish(true)
        events.stop()
        checkEvents("playback_started", "episode_changed", "playback_finished")
        assertEquals(2, log[1].item?.episode)
    }

    @Test fun independentEpisodesCanSendFinishAndStart() {
        val separate = on.copy(continuous = false)
        start(first, separate)
        events.finish(false)
        start(second, separate)
        checkEvents("playback_started", "playback_finished", "playback_started")
    }

    @Test fun manualSkipAndNormalSeriesEnd() {
        start(first)
        start(second)
        events.finish(false)
        checkEvents("playback_started", "episode_changed", "playback_finished")
    }

    @Test fun liveIsExplicitAndNamesTheChannel() {
        start(channel, on.copy(live = true))
        val json = Json.parseToJsonElement(log.single().json()).jsonObject
        assertEquals("live_tv", json["content_type"]?.jsonPrimitive?.content)
        assertEquals("Sports", json["channel_name"]?.jsonPrimitive?.content)
    }

    @Test fun recognizesLongEndCreditsButNotOpeningOrPostCredits() {
        val chapters = listOf(PlayerChapter(0, "Opening Credits"), PlayerChapter(420000, "End Credits"),
            PlayerChapter(980000, "Post-Credits"))
        for (ms in listOf(0L, 419999, 420000, 420001, 980000)) {
            events.update(on, movie, true, false, ms, 1000000, chapters)
        }
        checkEvents("playback_started", "chapter_changed", "credits_started", "chapter_changed")
        assertEquals(980000L, log[2].chapter?.end)
        assertFalse(log.last().chapter!!.credits)
    }

    @Test fun plainAndClosingCreditsChaptersCount() {
        for (title in listOf("Credits", "Closing Credits", " end credits ")) {
            val item = movie.copy(key = title)
            start(item)
            events.update(on, item, true, false, 500000, 1000000, listOf(PlayerChapter(420000, title)))
            assertEquals("credits_started", log.last().event, title)
        }
    }

    @Test fun apiCreditsWorkWithChaptersOffAndNoTimeGuess() {
        val options = on.copy(chapters = false)
        events.update(options, movie, true, false, 999999, 1000000)
        checkEvents("playback_started")
        val markers = listOf(SkipInterval(880.0, 1000.0, "movie-credits", "introdb"))
        events.update(options, movie, true, false, 890000, 1000000, intervals = markers)
        checkEvents("playback_started", "credits_started")
        assertNull(log.last().chapter)
    }

    @Test fun markerOptionsCanBothBeDisabled() {
        val options = on.copy(chapters = false, credits = false)
        events.update(options, movie, true, false, 420000, 1000000, listOf(PlayerChapter(0, "Credits")))
        checkEvents("playback_started")
        assertNull(log.single().chapter)
    }

    @Test fun postMatchesSampleAndDoesNotLeakInternalKeys() {
        val marker = ChapterMarker(0, "Opening", 0, 420000, false)
        val event = PlaybackEvent("playback_started", movie, 0, 10015209, marker, time = 0)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(204))
            assertTrue(postWebhook(webhookClient(), server.url("/api/webhook/test").toString(), event))
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
            val text = request.body.readUtf8()
            assertFalse(text.contains(movie.key))
            assertEquals(Json.parseToJsonElement("""
                {"event":"playback_started","reason":null,"content_type":"movie","title":"Dune: Part Two",
                "series_title":null,"season":null,"episode":null,"channel_name":null,
                "position_ms":0,"duration_ms":10015209,
                "chapter":{"index":0,"title":"Opening","type":"content","start_ms":0,"end_ms":420000},
                "timestamp":"1970-01-01T00:00:00Z"}
            """), Json.parseToJsonElement(text))
        }
    }

    @Test fun neverForwardSecretOrViewingDataToRedirect() {
        MockWebServer().use { server ->
            val endpoint = server.url("/api/webhook/test").toString()
            server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", server.url("/other")))
            server.enqueue(MockResponse().setResponseCode(200))
            val event = PlaybackEvent("playback_started", movie.copy(title = "https://host/private"))
            assertFalse(postWebhook(webhookClient(), endpoint, event))
            assertEquals(1, server.requestCount)
            assertFalse(server.takeRequest().body.readUtf8().contains("private"))
        }
    }

    @Test fun acceptsHttpsAndLocalHttpOnly() {
        listOf("https://example.org/hook", "http://homeassistant.local:8123/hook",
            "http://192.168.0.1/hook", "http://10.0.2.2/hook", "http://172.31.255.1").forEach {
            assertTrue(validWebhook(it))
        }
        listOf("", "file:///private", "http://example.org", "http://10.0.0.1.example.org",
            "http://172.32.0.1", "https://user:pass@example.org", "https://example.org/#token").forEach {
            assertFalse(validWebhook(it))
        }
    }
}
