package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.*
import org.junit.Test

class ChannelFamiliesTest {
    private var next = 0
    private fun feed(provider: Int, name: String, group: String = "General", id: String? = null) = LiveChannel(
        "${next++}", "p$provider", "Provider $provider", name, id, null, null,
        "p$provider/$group", group, next, "https://example.invalid/$next"
    )

    private fun names(channels: List<LiveChannel>) = channels.map { it.name }
    private fun families(vararg channels: LiveChannel) = ChannelFamilies.load(channels.toList(), null)

    @Test fun everyWayOfWritingACountryTagIsOneChannel() {
        val channels = listOf("CA| Northstar", "CA - Northstar", "CA: Northstar", "[CA] Northstar", "(CA) Northstar",
            "|CA| Northstar", "┃CA┃ Northstar", "CAN| Northstar", "CANADA: Northstar", "CA ▎ Northstar", "CA • Northstar",
            "CA VIP: Northstar", "4K| CA: Northstar", "CA HD| Northstar", "VIP: Northstar", "HD | Northstar")
            .mapIndexed { i, name -> feed(i + 1, name) } + feed(20, "Northstar", "CA| NEWS") + feed(21, "Northstar", "Canada")
        val index = ChannelFamilies.load(channels, null)
        assertEquals(channels.size - 1, index.backups(channels[0].key).size)
        for (ch in channels.filterNot { it.name.startsWith("VIP") || it.name.startsWith("HD ") }) {
            assertEquals(ch.name, "ca", index.members(ch.key)!!.first { it.channel.key == ch.key }.country)
        }
    }

    @Test fun otherCountriesAreListedAfterTheOwnCountryAndUntaggedLast() {
        val own = feed(1, "CA: Summit")
        val other = feed(2, "US: Summit")
        val untagged = feed(3, "Summit")
        val same = feed(4, "Summit HD", "CA| DOCS")
        val index = families(own, other, untagged, same)
        assertEquals(listOf(same, other, untagged), index.backups(own.key))
        // Switching by itself tries the untagged copy before another country's.
        assertEquals(listOf(same, untagged, other), index.automatic(own.key))
        assertEquals(listOf(same), index.sameCountry(own.key))
    }

    @Test fun aBrandBeforeASeparatorIsNotACountry() {
        val movies = feed(1, "FX - Movies", "US| ENTERTAINMENT")
        val plain = feed(2, "US: FX Movies HD", "US| ENTERTAINMENT")
        val news = feed(3, "BBC | News", "UK| NEWS")
        val bbc = feed(4, "UK: BBC News", "UK| NEWS")
        val other = feed(5, "US: News", "US| NEWS")
        val index = families(movies, plain, news, bbc, other)
        assertEquals(listOf(plain), index.backups(movies.key))
        assertEquals(listOf(bbc), index.backups(news.key))
        assertTrue(index.backups(other.key).isEmpty())
    }

    @Test fun codesWithTwoMeaningsNeedTheGroupOrGuide() {
        val untold = feed(1, "AR: Pampa")
        val argentina = feed(2, "AR: Pampa", "ARGENTINA")
        val california = feed(3, "CA: Pampa", "US| LOCAL")
        val index = families(untold, argentina, california)
        fun country(ch: LiveChannel) = index.members(ch.key)!!.first { it.channel.key == ch.key }.country
        assertEquals("", country(untold))
        assertEquals("ar", country(argentina))
        assertEquals("us", country(california))
    }

    @Test fun eastAndUnmarkedGoTogetherAfterExactCopiesButWestAndTimeShiftDoNot() {
        val plain = feed(1, "US: Canyon")
        val east = feed(2, "US: Canyon East")
        val exact = feed(3, "US| Canyon HD")
        val west = feed(4, "US: Canyon West")
        val pacific = feed(5, "US: Canyon Pacific")
        val later = feed(6, "US: Canyon +1")
        val index = families(plain, east, exact, west, pacific, later)
        assertEquals(listOf(exact, east), index.backups(plain.key))
        assertTrue(index.backups(west.key).isEmpty())
        assertTrue(index.backups(later.key).isEmpty())
        // The guide keeps East on its own row.
        assertEquals(listOf(listOf(plain, exact)), index.rowGroups())
    }

    @Test fun eastAndUnmarkedAreCopiesWhateverEachProvidersGuideIdSays() {
        val names = listOf("CA: CTV Comedy East", "CA: CTV Comedy", "CA - CTV COMEDY EAST HD", "CTV Comedy Channel",
            "CA| CTV COMEDY CHANNEL HD", "CA - CTV COMEDY CHANNEL HD")
        // Guide ids written each provider's own way, or not at all.
        val ids = listOf("ctvcomedyeast.ca", "CTVComedy.ca", null, "ctvcomedychannel.ca", "I123.guide.ca", null)
        val channels = names.mapIndexed { i, name -> feed(i + 1, name, id = ids[i]) }
        val index = ChannelFamilies.load(channels, null)
        for (ch in channels) assertEquals(ch.name, channels.size - 1, index.backups(ch.key).size)
    }

    @Test fun channelAtTheEndOfALongerNameIsNotPartOfIt() {
        val short = feed(1, "US: Summit News")
        val long = feed(2, "US: Summit News Channel")
        val golf = feed(3, "US: The Golf Channel")
        val bare = feed(4, "US: Golf")
        val index = families(short, long, golf, bare)
        assertEquals(listOf(long), index.backups(short.key))
        // A one-word name keeps it: "Golf Channel" is not any feed called "Golf".
        assertTrue(index.backups(bare.key).isEmpty())
    }

    @Test fun accentsQuebecAndProviderTagsDoNotSplitAFrenchCanadianChannel() {
        val names = listOf("QC: SUPER \u00c9CRAN 1", "CA: SUPER \u00c9CRAN 1", "PRIME| SUPER \u00c9CRAN 1 (RAW)", "Super Ecran 1",
            "CA| SUPER ECRAN 1 HD", "CAFR - SUPER ECRAN 1 HEVC", "CAFR - SUPER ECRAN 1 HD")
        val channels = names.mapIndexed { i, name -> feed(i + 1, name) }
        val index = ChannelFamilies.load(channels, null)
        for (ch in channels) assertEquals(ch.name, channels.size - 1, index.backups(ch.key).size)
    }

    @Test fun aFrenchCanadianCopyComesAfterEveryOtherCopy() {
        val english = feed(1, "CA: Peak")
        val french = feed(2, "CAFR - Peak")
        val american = feed(3, "US: Peak")
        val group = feed(4, "Peak", "CA FR| SPORTS")
        val index = families(english, french, american, group)
        assertEquals(setOf(american, group, french), index.automatic(english.key).toSet())
        assertEquals(american, index.automatic(english.key).first())
        assertTrue(index.sameCountry(english.key).isEmpty())
        assertEquals(listOf(group), index.sameCountry(french.key))
        // The guide keeps each language on its own row.
        assertEquals(listOf(listOf(french, group)), index.rowGroups())
    }

    @Test fun numbersLanguagesAndEventSlotsStayApart() {
        val one = feed(1, "US: Rally 1")
        val joined = feed(2, "US| Rally1 HD")
        val two = feed(3, "US: Rally 2")
        val english = feed(1, "CA: Peak")
        val french = feed(2, "CA: Peak (FR)")
        val frenchGroup = feed(3, "Peak", "CA FR| SPORTS")
        val event = feed(1, "US: Event 1")
        val eventTwo = feed(2, "US| Event 1")
        val index = families(one, joined, two, english, french, frenchGroup, event, eventTwo)
        assertEquals(listOf(joined), index.backups(one.key))
        assertEquals(listOf(frenchGroup, english), index.backups(french.key))
        assertEquals(listOf(french, frenchGroup), index.backups(english.key))
        assertTrue(index.backups(event.key).isEmpty())
    }

    @Test fun theSavedMatchesGiveTheSameAnswers() {
        val folder = java.nio.file.Files.createTempDirectory("families").toFile()
        val file = GuideStationCache.fileIn(folder)
        val catalog = listOf(feed(1, "CA: Summit"), feed(2, "US: Summit East"), feed(3, "Summit")) +
            (1..1000).map { feed(1, "Local station $it") } + feed(4, "CAFR - Summit")
        val fresh = ChannelFamilies.load(catalog, file)
        assertTrue(file.isFile)
        val saved = ChannelFamilies.load(catalog, file) { error("matched again") }
        for (ch in catalog.take(3) + catalog.last()) {
            assertEquals(names(fresh.backups(ch.key)), names(saved.backups(ch.key)))
            assertEquals(names(fresh.automatic(ch.key)), names(saved.automatic(ch.key)))
        }
        folder.deleteRecursively()
    }

    @Test fun aLeagueOrPackageInFrontOfAStationNameIsNotPartOfIt() {
        val plain = feed(1, "US: Summit TV", "US| SPORTS")
        val league = feed(2, "NBA: Summit TV HD", "US| SPORTS")
        val network = feed(3, "US: Summit Network", "US| SPORTS")
        val dashed = feed(4, "NFL - Summit Network HD", "US| SPORTS")
        val action = feed(5, "US: Summit Action (EAST)", "US| SPORTS")
        val packaged = feed(6, "AT&T: Summit Action", "US| SPORTS")
        val index = families(plain, league, network, dashed, action, packaged)
        assertEquals(listOf(league), index.backups(plain.key))
        assertEquals(listOf(dashed), index.backups(network.key))
        assertEquals(listOf(packaged), index.backups(action.key))
    }

    @Test fun aLeagueTagStaysWhenWhatFollowsIsNotAStation() {
        val tv = feed(1, "NBA: TV", "US| SPORTS")
        val bare = feed(2, "US: TV", "US| SPORTS")
        val team = feed(3, "NHL: Summit Hawks", "US| SPORTS")
        val other = feed(4, "US: Summit Hawks", "US| SPORTS")
        val index = families(tv, bare, team, other)
        assertTrue(index.backups(tv.key).isEmpty())
        assertTrue(index.backups(team.key).isEmpty())
    }

    @Test fun aNorthAmericaTagBeforeTheCountryStillNamesIt() {
        val event = feed(1, "Summit Arena", "|NA| USA SPORTS EVENTS")
        val tagged = feed(2, "US: Summit Arena")
        val index = families(event, tagged)
        assertEquals("us", index.members(event.key)!!.first { it.channel.key == event.key }.country)
        for (group in listOf("|NA| USA XCBA", "|NA| USA SUMMIT+ ᴴᴰ")) {
            val copy = feed(1, "Summit Court", group)
            val both = families(copy, feed(2, "US: Summit Court"))
            assertEquals(group, "us", both.members(copy.key)!!.first { it.channel.key == copy.key }.country)
        }
    }
}
