package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsAutoplayTest {
    private fun match(key: String, score: Int = 100) = ChannelMatch(
        LiveChannel(key, key, key, key, null, null, null, "sports", "Sports", 1, "https://fixture.invalid/$key.ts"),
        score, MatchReason.Legacy(""), null, null, false,
    )

    @Test fun gamesStayOffUntilAModeIsPickedAndExplicitChoicesRoundTrip() {
        assertEquals(SportsAutoplayMode.OFF, SportsSettings.fromJson("{}").gameAutoplay)
        val now = SportsSettings(gameAutoplayChoice = SportsAutoplayMode.IMMEDIATE)
        assertEquals(SportsAutoplayMode.IMMEDIATE, SportsSettings.fromJson(now.toJson()).gameAutoplay)
        // Not picked yet: nothing saved, so sync never carries this TV's default to the phone.
        assertEquals(false, org.json.JSONObject(SportsSettings().toJson()).has("gameAutoplay"))
        assertEquals(3, SportsSettings.fromJson("""{"gameAutoplayChecks":100}""").gameAutoplayChecks)
        val saved = SportsSettings(gameAutoplayChoice = SportsAutoplayMode.CHECK, gameAutoplayChecks = 5)
        val restored = SportsSettings.fromJson(saved.toJson())
        assertEquals(SportsAutoplayMode.CHECK, restored.gameAutoplay)
        assertEquals(5, restored.gameAutoplayChecks)
    }

    @Test fun checkedAutoplayPicksTheBestWorkingFeedAndRespectsPermissions() {
        val failed = match("UHD")
        val lowerRate = match("1080p30")
        val higherRate = match("1080p60")
        val ranked = listOf(failed, lowerRate, higherRate)
        val checks = mapOf(
            failed.channel.key to SportsProbeResult(SportsProbeStatus.UNAVAILABLE, height = 2160),
            lowerRate.channel.key to SportsProbeResult(SportsProbeStatus.WORKING, height = 1080, frameRate = 30f),
            higherRate.channel.key to SportsProbeResult(SportsProbeStatus.WORKING, height = 1080, frameRate = 60f),
        )
        assertEquals(higherRate, SportsAutoplay.pick(ranked, checks, SportsChannelSort()) { true })
        assertEquals(lowerRate, SportsAutoplay.pick(ranked, checks, SportsChannelSort()) { it != higherRate })
        assertNull(SportsAutoplay.pick(ranked, checks, SportsChannelSort()) { it == failed })
        assertNull(SportsAutoplay.pick(ranked, checks.filterKeys { it == failed.channel.key }, SportsChannelSort()) { true })
    }

    @Test fun sourceOrderAndManualPicksApplyBeforeQuality() {
        val preferred = match("preferred")
        val other = match("other")
        val pinned = match("pinned", score = 150)
        val sources = SportsChannelSort.from(LiveTvSettings(backupSourceOrder = "preferred\nother\npinned"))
        val dupe = listOf(other, preferred, other, pinned)
        assertEquals(listOf(pinned, preferred, other), SportsAutoplay.candidates(dupe, sources))
        val checks = mapOf(
            preferred.channel.key to SportsProbeResult(SportsProbeStatus.WORKING, height = 720),
            other.channel.key to SportsProbeResult(SportsProbeStatus.WORKING, height = 2160),
        )
        assertEquals(preferred, SportsAutoplay.pick(dupe, checks, sources) { true })
        val withPinned = checks + (pinned.channel.key to SportsProbeResult(SportsProbeStatus.WORKING, height = 480))
        assertEquals(pinned, SportsAutoplay.pick(dupe, withPinned, SportsChannelSort()) { true })
    }
}
