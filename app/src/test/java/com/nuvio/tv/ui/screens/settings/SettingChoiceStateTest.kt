package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.settings.sharing.SharingCatalog
import com.nuvio.tv.settings.sharing.SharingRules
import com.nuvio.tv.settings.sharing.SharingScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingChoiceStateTest {
    private fun field(id: String) = SharingCatalog.byId.getValue(id)
    private val scores = field("live/sports#hideScores")
    private val heavy = field("live/sports#videoWindow")

    @Test fun anUntouchedSettingIsForEveryoneEverywhere() {
        val state = choiceState(listOf(scores), SharingRules(), 1)
        assertEquals(ChoiceProfiles.ALL, state.profiles)
        assertEquals(ChoiceDevices.ALL, state.devices)
        assertTrue(state.editable)
    }

    @Test fun aSpeedSettingStaysOnThisDeviceUntilChosen() {
        assertEquals(ChoiceDevices.THIS, choiceState(listOf(heavy), SharingRules(), 1).devices)
    }

    @Test fun aProfileChoiceShowsOnlyForThatProfile() {
        val rules = SharingRules().withScope(scores, 2, SharingScope.THIS_PROFILE)
        assertEquals(ChoiceProfiles.ONE, choiceState(listOf(scores), rules, 2).profiles)
        assertEquals(ChoiceProfiles.ALL, choiceState(listOf(scores), rules, 1).profiles)
    }

    @Test fun aRowStandingForTwoChoicesSaysWhenTheyDiffer() {
        val checks = listOf(field("live/sports#autoCheckChannels"), field("live/sports#checkChannelsDuringPlayback"))
        val rules = SharingRules().withSync(checks[0], 1, true).withSync(checks[1], 1, false)
        assertEquals(ChoiceDevices.MIXED, choiceState(checks, rules, 1).devices)
    }

    @Test fun choicesThatStartOutDifferentAreNotCalledDifferentUntilSomeoneChangesThem() {
        val kept = SharingCatalog.byId.values.first { it.id.startsWith("live/") && it.performance && it.deviceOnly == null && !it.ownerManaged }
        val sent = field("live/sports#autoSwitch")
        assertEquals(ChoiceDevices.USUAL, choiceState(listOf(kept, sent), SharingRules(), 1).devices)
        val changed = SharingRules().withSync(sent, 1, false)
        val other = field("live/sports#bestChannelFirst")
        assertEquals(ChoiceDevices.MIXED, choiceState(listOf(sent, other), changed, 1).devices)
    }

    @Test fun theParentalLockIsShownButNotChangeable() {
        val state = choiceState(listOf(field("live/parental_pin")), SharingRules(), 1)
        assertTrue(state.always)
        assertFalse(state.editable)
        assertEquals(ChoiceDevices.ALL, state.devices)
    }

    @Test fun everyRowChoiceNamedOnAPageExists() {
        val pages = java.io.File("src/main/java/com/nuvio/tv/ui/screens/settings").listFiles()!!
            .filter { it.name.endsWith("SettingsContent.kt") }
        val named = pages.flatMap { Regex("\"(live/[a-z_]+(#[A-Za-z]+)?)\"").findAll(it.readText()).map { m -> m.groupValues[1] }.toList() }
        assertTrue(named.size > 20)
        assertEquals(emptyList<String>(), named.filter { it !in SharingCatalog.byId })
    }

    @Test fun theSportsPageLineCoversExactlyWhatItsRowsDo() {
        val source = java.io.File("src/main/java/com/nuvio/tv/ui/screens/settings/SportsSettingsContent.kt").readText()
        fun keys(text: String) = Regex("\"(live/[a-z_]+(#[A-Za-z]+)?)\"").findAll(text).map { it.groupValues[1] }.toSet()
        val listed = source.substringAfter("SPORTS_SECTION_KEYS: Map").substringBefore("\n)\n")
        val rows = source.lines().filter { "ChoiceRow(" in it }.joinToString("\n")
        assertEquals(keys(rows), keys(listed))
    }

    @Test fun eachLiveTvTabLineCoversWhatItsRowsDo() {
        val source = java.io.File("src/main/java/com/nuvio/tv/ui/screens/settings/LiveTvSettingsContent.kt").readText()
        fun keys(text: String) = Regex("\"((live|shared:[a-z_]+)/[a-z0-9_]+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        val listed = source.substringAfter("LIVE_SECTION_KEYS: Map").substringBefore("\n)\n")
        val rows = source.lines().filter { "ChoiceRow(" in it }.joinToString("\n")
        assertEquals(keys(rows), keys(listed))
    }
}
