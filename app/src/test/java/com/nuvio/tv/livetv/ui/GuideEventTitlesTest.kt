package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.guide.GuideEventTitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideEventTitlesTest {
    @Test fun dedicatedEventGroupsAndParsedSlotsKeepOrdinaryStationsOut() {
        val name = "NFL: 9 кръг: Атланта Фалкънс - Синсинати Бенгалс (Trex · BG| MAX SPORT 3 FHD)"
        for (group in listOf("Events · American Football", "Live Events", "US| NBA PPV", "US| PAY PER VIEW")) {
            assertEquals(group, name, GuideEventTitles.dedicatedTitle(name, group))
        }
        assertEquals("決勝", GuideEventTitles.dedicatedTitle("ESPN+ 05 | 決勝", "Sports", slotTitle = "決勝"))
        for (group in listOf("US Sports", "Current Events", "News", "Eventful", "")) {
            assertNull(group, GuideEventTitles.dedicatedTitle("FOX 53 Pittsburgh", group))
        }
    }

    @Test fun nonEnglishScriptsAreRecognizedBehindProviderAndScheduleLabels() {
        listOf(
            "ПРЯКО, NFL: Сан Франциско 49 - Сиатъл Сийхоукс (Strong8K · BG: MAX SPORT 2 HD)",
            "LIVE | نهائي الكأس", "NBA: Τελικός", "גמר הגביע", "एनबीए फाइनल", "ไทยลีก รอบชิง",
            "NBA 決勝 Nov 29 2:00PM ET (2026-11-29 14:01:00)", "NBA总决赛", "FC東京 vs 大阪", "농구 결승",
            "ფინალი", "የዋንጫ ፍጻሜ", "𠀀𠀁",
        ).forEach { assertTrue(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun aNumberedSlotOrSchedulePlaceholderIsNotAReadableEventName() {
        listOf("Live Event 001", "ESPN+ 58", "PPV #12", "Schedule unavailable",
            "|US| ESPN+ PPV 013", "US (ESPN+ 075)", "No information", "Live Event 001 (New)",
        ).forEach { assertTrue(it, GuideEventTitles.isGenericSlotTitle(it)) }
        listOf("Eagles vs Cowboys", "UFC 300", "Live Event 001 | Eagles vs Cowboys", "PPV #12: Cup Final")
            .forEach { assertFalse(it, GuideEventTitles.isGenericSlotTitle(it)) }
    }

    @Test fun explicitLatinScriptBroadcastLabelsButNotAccentedNamesAreEvidence() {
        listOf(
            "En directo: Madrid vs Barcelona", "Lyon vs Marseille (en direct)", "Porto x Benfica AO VIVO",
            "Milan – Napoli [in diretta]", "Warszawa (na żywo)", "Trực tiếp: Hà Nội – Đà Nẵng",
        ).forEach { assertTrue(it, GuideEventTitles.isClearlyNonEnglish(it)) }
        listOf("São Paulo vs Montréal", "München – Zürich (DE)", "Copa del Rey", "En Vivo Festival",
            "Watch the En Vivo Festival", "İstanbul vs Chelsea", "Μαρία vs Williams",
        ).forEach { assertFalse(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun markedRoundNamesAreEvidenceButSharedWordsAndNamesStayVisible() {
        listOf("Cuartos de final: Madrid vs Sevilla", "Quarts de finale : Lyon - Lille",
            "Quartas de final: Porto x Braga", "Quarti di finale: Roma - Napoli", "Halbfinale: Wien – Graz",
        ).forEach { assertTrue(it, GuideEventTitles.isClearlyNonEnglish(it)) }
        listOf("Champions League Final: München vs Lyon", "Road to the Halbfinale",
            "Cuartos de final: Madrid vs Sevilla / Quarterfinal: Madrid vs Sevilla",
        ).forEach { assertFalse(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun localizedSportHeadingsApplyToEnglishTeamNamesAndNumericSeasons() {
        listOf(
            "Hokej na ledu (M): B. Bruins - Canucks, NHL 2026/2027 - Hokej: NHL: Boston Bruins - Vancouver Canucks (Trex · SI| ARENA SPORT 3)",
            "Hokej na ledu – NHL: Boston – Vancouver (Trex · HR| ARENA SPORT 5 …",
            "Košarka - Euroleague: Real Madrid - Crvena zvezda", "Košarka (ž) - Kv. za EP 2027: Holandija - Srbija",
            "Koszykówka mężczyzn: NBA - mecz: San Antonio Spurs - Golden State Warriors",
            "Jääkiekko: NHL - Vancouver Canucks - New York Rangers", "Ishockey: NHL - Seattle Kraken - Carolina Hurricanes",
            "Basketboll: Procredit Superliga Peja - Sigal Prishtina", "Basketbols. EuroCup. Aris - Rīgas Zeļļi",
            "Nogomet: Real Madrid - Barcelona", "Odbojka (Ž): Zagreb - Split", "Rukomet: Nantes - Berlin",
            "Fútbol: Miami vs Seattle", "Fußball: Köln - Bayern", "Američki fudbal - NFL: New York Giants - Washington Commanders",
            "Μπάσκετ: Real Madrid - Barcelona", "Баскетбол: San Antonio Spurs - Golden State Warriors",
            "كرة السلة: Boston - Toronto", "篮球：Boston - Toronto",
            "Άρης - Ρίγα Ζέλι : EuroCup 2026/27",
        ).forEach { assertTrue(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun nativeCompetitionAndMarkedGenreLabelsSurviveNestedOrTruncatedFeedFooters() {
        listOf(
            "EVROLIGA: Real Madrid - Crvena zvezda, košarka (Strong8K · PL VIP: POLSAT SPORT)",
            "Bugarska - Hrvatska, Košarka, Kvalifikacije za EP (Ž)", "NFL: New York Giants - Washington Commanders, američki fudbal",
            "Roma - Ulm (košarka)", "14:00 Samara - CSKA Košarka VTB LIGA",
            "Euroliga de baloncesto - Panathinaikos Atenas - Barça", "Liga Mistrzów w hokeju - HC Davos - HC Plzen",
            "Vitória Guimarães x FC Porto - Liga Betclic Basquetebol Masculino : Vitória Guimarães x FC Porto",
            "Copa Mundial de Béisbol Sub-23 WBSC 2026 - Súper Ronda: Puerto Rico vs. Venezuela",
            "Férfi kosárlabda NB I - Atomerőmű SE - Alba Fehérvár mérkőzés",
            "Basketball: EM-kvalifikation for kvinder - Danmark-Portugal", "Basket 3x3 - World Tour: Zaisan, grupna faza",
            "決勝 (Trex · US| VEGAS34 (KMCC) LAS VEGAS)", "決勝 (Dream 4K · |SLOV| TV 3",
        ).forEach { assertTrue(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun translatedSegmentsNeutralRegionalFeedsAndForeignProperNamesStayVisible() {
        listOf(
            "Hokej na ledu – NHL: Boston – Vancouver | Bruins at Canucks",
            "Jääkiekko: NHL - Boston - Seattle / NHL Hockey: Boston at Seattle",
            "Hokej: NHL: Boston - Seattle - Ice Hockey: Boston at Seattle",
            "NHL 26/27: Vancouver Canucks - New York Rangers (Trex · NOR| SPORT 1)",
            "NHL Hockey : Nashville Predators at Vegas Golden Knights (Trex · US| VEGAS34 (KMCC) LAS VEGAS)",
            "Basketball: NBA - Philadelphia 76ers-Boston Celtics", "EuroLeague Basketball - Paris - Fenerbahçe Tarfin İstanbul",
            "Fútbol Club Barcelona vs Chelsea", "Inside the World of Fútbol", "Hokej Academy at Boston",
            "Capitanes de Ciudad de México vs. Laketown Squadron", "Seattle at Toronto (Dream 4K · |GR| FÚTBOL)",
        ).forEach { assertFalse(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun feedRegionPictureQualityAndNewMarksAreNotEnglishTranslations() {
        listOf("BG | NFL: Синсинати - Ню Орлиънс (New)", "NEW: [JP] ＮＢＡ 決勝 (HD)",
            "[GR] Τελικός | 4K HDR 50 FPS", "(IL) גמר הגביע [UHD]", "FR: نهائي | 1080p60 FHD",
            "NBA 决赛 (Trex · BG| MAX SPORT 3 FHD) (New)",
        ).forEach { assertTrue(it, GuideEventTitles.isClearlyNonEnglish(it)) }
        listOf("US vs Россия", "[US] Washington vs Toronto (New)", "4K | 東京 vs San Diego")
            .forEach { assertFalse(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }

    @Test fun mixedOrAmbiguousTitlesStayVisible() {
        listOf(
            "決勝 / Championship Final", "Nations Cup | كأس الأمم", "Chelsea vs アーセナル", "Εθνικός vs FC Basel",
            "En directo: Madrid vs Barcelona / Madrid vs Barcelona", "NFL 07 | 19:30", "⚽ — 2026", "",
        ).forEach { assertFalse(it, GuideEventTitles.isClearlyNonEnglish(it)) }
    }
}
