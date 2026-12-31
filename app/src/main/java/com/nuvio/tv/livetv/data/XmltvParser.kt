package com.nuvio.tv.livetv.data

import android.util.Xml
import com.nuvio.tv.domain.model.normalizeLanguageCode
import com.nuvio.tv.livetv.guide.GuideEventTitles
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.SUB_TITLE_MARK
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.Locale

data class XmltvChannel(
    val id: String,
    val displayNames: List<String>,
    val icon: String?
)

data class XmltvResult(
    val channels: Map<String, XmltvChannel>,
    /** Programs keyed by XMLTV channel id, sorted by start time. */
    val programs: Map<String, List<EpgProgram>>,
    /** Reading stopped early here (a broken file): what was read before it is kept. */
    val error: String? = null,
    /**
     * Every channel id the guide's shows mention, kept or not (just the ids). For guides with no
     * channel list, so Change EPG can still offer all of them.
     */
    val programChannelIds: Set<String> = emptySet()
)

/** How the shows of one guide were read (see [XmltvParser.read]). */
internal class GuideReadCount {
    /** Shows read straight from the file's bytes. */
    var quick = 0
    /** Shows read by the XML parser: one unusual show at a time, or every show once [handedOver]. */
    var careful = 0
    /** Shows passed over from their first tag: a channel that isn't wanted, or outside the time window. */
    var passedOver = 0
    /** The rest of the guide went to the XML parser, because its shape could not be followed. */
    var handedOver = false
}

/**
 * Streaming XMLTV parser. Large provider guides are often 50–200 MB, so only
 * programs inside [windowStartMs, windowEndMs] and (once the channel list has
 * been read) only channels that match the playlist are kept in memory.
 */
object XmltvParser {

    /** Storing the shows failed (see `flush`): never mistaken for a broken file. */
    internal class StoreFailed(cause: Exception) : RuntimeException(cause)

    internal data class ProgrammeTitle(val text: String, val language: String?)

    fun parse(
        input: InputStream,
        windowStartMs: Long,
        windowEndMs: Long,
        /**
         * For a guide with no channel list before its shows (so [selectChannels] can't pick
         * any and returns null): whether to keep a channel's shows, asked once per channel id.
         * Null keeps them all. Without it, every show in a big guide was held in memory, which
         * on a low-memory box could slow the app down or close it.
         * (Before [selectChannels], so `parse(…) { channels -> … }` still means selectChannels.)
         */
        keepUnlisted: ((String) -> Boolean)? = null,
        /**
         * Hands over each channel's shows as soon as that channel's run of shows ends (guides list
         * a channel's shows together), instead of keeping the whole guide in memory. A channel whose
         * shows are split up arrives in more than one part. With it, the result has no programs.
         */
        onPrograms: ((String, List<EpgProgram>) -> Unit)? = null,
        /**
         * Some guides list each channel just before its own shows instead of all of them at the
         * top: whether to keep the shows of a channel listed after [selectChannels] was asked.
         */
        selectLater: ((XmltvChannel) -> Boolean)? = null,
        selectChannels: (Map<String, XmltvChannel>) -> Set<String>?
    ): XmltvResult = read(input, windowStartMs, windowEndMs, keepUnlisted, onPrograms, selectLater, selectChannels = selectChannels)

    /**
     * Just the guide's channel list (the short part at the top of the file): reading stops at the
     * first show. The stop is made by throwing from [parse]'s channel choice, which [read] takes
     * for a guide broken at that point and keeps what was read, so the list is in the result. A
     * guide with channels and no shows is read to its end.
     */
    fun channelList(input: InputStream): Map<String, XmltvChannel> =
        parse(input, 0L, 0L) { throw ChannelListRead() }.channels

    private class ChannelListRead : RuntimeException("channel list read")

    /** [parse], with the choices the tests need: which way to read, and a count of what was read how. */
    internal fun read(
        input: InputStream,
        windowStartMs: Long,
        windowEndMs: Long,
        keepUnlisted: ((String) -> Boolean)? = null,
        onPrograms: ((String, List<EpgProgram>) -> Unit)? = null,
        selectLater: ((XmltvChannel) -> Boolean)? = null,
        byBytes: Boolean = true,
        count: GuideReadCount? = null,
        blockSize: Int = 0,
        selectChannels: (Map<String, XmltvChannel>) -> Set<String>?
    ): XmltvResult {
        val reading = Reading(windowStartMs, windowEndMs, keepUnlisted, onPrograms, selectLater, selectChannels, count)
        var parser: XmlPullParser? = null
        var error: String? = null
        try {
            // Tidy stretches of the guide are read straight from its bytes, which is several times
            // quicker on a TV box. The XML parser reads whatever that can't follow, and always
            // the guide's end, so a broken guide is reported just as it was before.
            val rest = if (byBytes) XmltvQuickReader(input, blockSize, reading).run() else input
            parser = openParser(rest)
            readAll(parser, reading)
            // The relaxed parser can report EOF without throwing when a download cuts off mid-document.
            if (reading.tvOpen) error = "line ${parser.lineNumber}: guide ended before </tv>"
        } catch (e: StoreFailed) {
            throw e.cause ?: e
        } catch (e: Exception) {
            // A guide broken partway (bad characters, cut off): keep everything read up to there
            // instead of throwing the whole guide away.
            error = "line ${runCatching { parser!!.lineNumber }.getOrDefault(-1)}: " +
                (e.message?.take(140) ?: e.javaClass.simpleName)
        }
        // The last channel's shows (also when the guide broke partway: what was read is kept).
        try { reading.finish() } catch (e: StoreFailed) { throw e.cause ?: e } catch (_: Exception) { }
        val sorted = reading.programs.mapValues { (_, list) -> orderedPrograms(list) }
        return XmltvResult(reading.channels, sorted, error, reading.seenIds)
    }

    internal fun openParser(input: InputStream): XmlPullParser = newParser().also { it.setInput(input, null) }

    /** A parser set up the way guides are read, with nothing to read yet. */
    internal fun newParser(): XmlPullParser {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        // Forgiving mode, like other IPTV apps: a stray "&" in a title, an HTML entity such as
        // &nbsp; or an unclosed tag no longer stops the whole guide from being read.
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        return parser
    }

    /** What one read of a guide has gathered so far, whichever way its parts are read. */
    internal class Reading(
        val windowStartMs: Long,
        val windowEndMs: Long,
        private val keepUnlisted: ((String) -> Boolean)?,
        private val onPrograms: ((String, List<EpgProgram>) -> Unit)?,
        private val selectLater: ((XmltvChannel) -> Boolean)?,
        private val selectChannels: (Map<String, XmltvChannel>) -> Set<String>?,
        val count: GuideReadCount?
    ) {
        val channels = LinkedHashMap<String, XmltvChannel>()
        val programs = HashMap<String, MutableList<EpgProgram>>()
        val providerIdentities = ProgrammeIdentityPool()
        val repeated = RepeatedText()
        val seenIds = HashSet<String>()
        var tvOpen = false
        private var wanted: Set<String>? = null
        private var wantedResolved = false
        private val wantedLater = HashSet<String>()
        private val unlistedAnswers = HashMap<String, Boolean>()
        private var bufId: String? = null
        private var buf = ArrayList<EpgProgram>()
        // The last show read for a channel, while its end isn't known (see [closeOpenShow]).
        private val openShows = HashMap<String, EpgProgram>()

        private fun flush() {
            val id = bufId ?: return
            // A failure while storing (storage full, database error) is not a broken guide file:
            // it goes up to the caller, so the update stops and the listings from before stay.
            if (buf.isNotEmpty()) onPrograms?.let { store ->
                try { store(id, orderedPrograms(buf)) } catch (e: Exception) { throw StoreFailed(e) }
            }
            buf = ArrayList()
            bufId = null
        }

        private fun keepShow(channelId: String, program: EpgProgram) {
            if (onPrograms != null) {
                if (bufId != channelId) { flush(); bufId = channelId }
                buf.add(program)
            } else {
                programs.getOrPut(channelId) { ArrayList() }.add(program)
            }
        }

        private fun endOpenShow(channelId: String, nextStart: Long?) {
            val program = openShows.remove(channelId) ?: return
            closeOpenShow(program, nextStart).takeIf { it.stopMs > windowStartMs }?.let { keepShow(channelId, it) }
        }

        /** A channel of the guide's list was read. */
        fun channelRead(channel: XmltvChannel) {
            val later = wanted != null && channel.id !in channels
            channels[channel.id] = channel
            if (later && selectLater?.invoke(channel) == true) wantedLater += channel.id
        }

        /**
         * A show of [channelId] starts: whether to keep it. The first show settles which channels
         * are wanted. Asking again about the same show changes nothing.
         */
        fun wants(channelId: String?): Boolean {
            if (!wantedResolved) {
                wanted = selectChannels(channels)
                wantedResolved = true
            }
            if (channelId == null) return false
            seenIds += channelId
            val chosen = wanted
            return when {
                chosen != null -> channelId in chosen || channelId in wantedLater
                keepUnlisted != null -> unlistedAnswers.getOrPut(channelId) { keepUnlisted.invoke(channelId) }
                else -> true
            }
        }

        /** A wanted show inside the time window was read. */
        fun showRead(channelId: String, program: EpgProgram) {
            endOpenShow(channelId, program.startMs)
            if (program.stopMs == NO_STOP) openShows[channelId] = program
            else keepShow(channelId, program)
        }

        fun finish() {
            openShows.keys.toList().forEach { endOpenShow(it, null) }
            flush()
        }
    }

    /** Reads the guide, or what is left of it, with the XML parser. */
    private fun readAll(parser: XmlPullParser, reading: Reading) {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "tv" -> if (parser.depth == 1) reading.tvOpen = true
                    "channel" -> readChannel(parser)?.let(reading::channelRead)
                    "programme" -> { // XMLTV's element name: keep this spelling
                        readShow(parser, reading)
                        // It ended at the next <programme> (it was never closed): read that one
                        // now rather than stepping past it.
                        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "programme") {
                            event = parser.eventType
                            continue
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG && reading.tvOpen && parser.depth == 1 && parser.name == "tv") {
                reading.tvOpen = false
            }
            event = parser.next()
        }
    }

    /** [parser] is on a show's first tag: reads the show, or steps over it when it isn't wanted. */
    private fun readShow(parser: XmlPullParser, reading: Reading) {
        val channelId = parser.getAttributeValue(null, "channel")
        if (reading.wants(channelId)) {
            val program = readWantedShow(parser, reading)
            if (program != null) {
                reading.count?.let { it.careful++ }
                reading.showRead(channelId!!, program)
            }
        } else {
            skipProgramme(parser)
        }
    }

    /** [parser] is on the first tag of a wanted show: the show, or null when it is outside the time window. */
    internal fun readWantedShow(parser: XmlPullParser, reading: Reading): EpgProgram? =
        readProgramme(parser, reading.windowStartMs, reading.windowEndMs, reading.providerIdentities, reading.repeated)

    internal fun skipShow(parser: XmlPullParser) = skipProgramme(parser)

    /** Stands in for a missing end while the channel's next show hasn't been read yet. */
    private const val NO_STOP = Long.MIN_VALUE

    /** A show with no end is never taken to run longer than this (a gap in the guide follows it). */
    private const val OPEN_SHOW_MAX_MS = 6 * 3_600_000L

    /** [program], which came without an end: it ends where the next one starts, or after an hour when there is none. */
    private fun closeOpenShow(program: EpgProgram, nextStart: Long?): EpgProgram {
        val stop = if (nextStart != null && nextStart > program.startMs) minOf(nextStart, program.startMs + OPEN_SHOW_MAX_MS)
            else program.startMs + 3_600_000L
        return program.copy(stopMs = stop)
    }

    /** Most guides already put a channel's shows in time order. Hand off the owned list without
     * copying it; sort only the occasional shuffled run. A flushed list is never reused. */
    private fun orderedPrograms(programs: MutableList<EpgProgram>): List<EpgProgram> {
        for (i in 1 until programs.size) {
            if (programs[i - 1].startMs > programs[i].startMs) {
                programs.sortBy { it.startMs }
                break
            }
        }
        return programs
    }

    internal fun readChannel(parser: XmlPullParser): XmltvChannel? {
        val id = parser.getAttributeValue(null, "id") ?: run { skip(parser); return null }
        val names = mutableListOf<String>()
        var icon: String? = null
        val depth = parser.depth
        var event = parser.next()
        while (!(event == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "display-name" -> readText(parser).takeIf { it.isNotBlank() }?.let { names.add(it.trim()) }
                    "icon" -> {
                        icon = parser.getAttributeValue(null, "src")
                        skip(parser)
                    }
                    else -> skip(parser)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = parser.next()
        }
        return XmltvChannel(id, names, icon)
    }

    /** The parts of one show as they are read, and the show they make ([build]). */
    internal class ShowFields {
        private var title: String? = null
        private var primaryLanguage: String? = null
        private var alternatives: MutableList<ProgrammeTitle>? = null
        private var desc: String? = null
        private var category: String? = null
        private var episode: String? = null
        private var subTitle: String? = null
        private var date: String? = null
        private var people: ArrayList<String>? = null
        var icon: String? = null
        var newTag = false

        fun clear() {
            title = null; primaryLanguage = null; alternatives = null; desc = null; category = null
            episode = null; subTitle = null; date = null; people = null; icon = null; newTag = false
        }

        fun title(lang: String?, raw: String) {
            val language = titleLanguage(lang)
            val text = raw.trim()
            val primary = title
            if (primary == null) {
                title = text
                primaryLanguage = language
            } else if (text.isNotEmpty()) {
                // Most programmes have just one title and need no list or script check.
                val candidates = alternatives ?: ArrayList<ProgrammeTitle>().also {
                    if (primary.isNotEmpty()) it.add(ProgrammeTitle(primary, primaryLanguage))
                    alternatives = it
                }
                candidates.add(ProgrammeTitle(text, language))
            }
        }
        fun subTitle(text: String) { if (subTitle == null) subTitle = text }
        fun desc(text: String) { if (desc == null) desc = text }
        fun category(text: String) { if (category == null) category = text }
        fun date(text: String) { if (date == null) date = text }
        fun episode(system: String?, text: String) {
            // An "onscreen" value that is only an id keeps the number already read.
            if (system == "onscreen" || episode == null) episode = formatEpisode(system, text) ?: episode
        }
        fun people(): MutableList<String> = people ?: ArrayList<String>().also { people = it }

        fun build(start: Long, stop: Long?, providerProgramId: String?, providerSourceIdentity: String?, repeated: RepeatedText): EpgProgram {
            // Only a bare year ("1990") is a release year. Many guides put the broadcast or episode
            // air date here instead ("20260929"), which would make every poster look "wrong year".
            val year = date?.trim()?.takeIf { it.length == 4 }?.toIntOrNull()?.takeIf { it in 1900..2100 }
                ?: yearIn(title) ?: yearIn(desc)
            // The sub-title (often a game's match-up: "College Football" / "Texas at LSU") leads the
            // description behind an invisible mark, so the guide can show it beside the title
            // without storing anything new (see EpgProgram.subTitle).
            val sub = subTitle?.trim()?.takeIf { it.isNotBlank() }?.let { if (it.length > 120) it.take(120).trimEnd() else it }
            val fullDesc = when {
                sub == null -> desc?.takeIf { it.isNotBlank() }
                desc.isNullOrBlank() -> "$SUB_TITLE_MARK$sub"
                else -> "$SUB_TITLE_MARK$sub\n$desc"
            }
            var englishTitle = title?.takeIf { it.isNotEmpty() && primaryLanguage == "en" }
            var onlyNonEnglishTitles = !title.isNullOrEmpty() && primaryLanguage != null && primaryLanguage != "en"
            alternatives?.let { candidates ->
                val preferred = candidates.firstOrNull { it.language == "en" && !GuideEventTitles.isClearlyNonEnglish(it.text) }
                    ?: candidates.firstOrNull { it.language == null && !GuideEventTitles.isClearlyNonEnglish(it.text) }
                // An unlabeled title is eligible in its own right, just like a single unlabeled title.
                // Leave the default alone when it is already the best such choice.
                englishTitle = preferred?.text?.takeIf { preferred.language == "en" || it != title }
                onlyNonEnglishTitles = preferred == null
            }
            return EpgProgram(
                startMs = start,
                stopMs = stop ?: NO_STOP,
                // Repeated words (titles, categories, icon links) are stored once instead of once per
                // show, and very long descriptions are cut: a big guide held several hundred thousand
                // listings in memory, which is what made huge playlists freeze.
                title = repeated.share(displayTitle(title.orEmpty().ifBlank { "No information" }, newTag)),
                description = fullDesc?.let { if (it.length > 800) it.take(800).trimEnd() + "…" else it },
                category = category?.trim()?.let(repeated::share),
                episode = episode?.let(repeated::share),
                icon = icon?.let(repeated::share),
                year = year,
                people = people?.take(12) ?: emptyList(),
                providerProgramId = providerProgramId,
                providerSourceIdentity = providerSourceIdentity,
                englishTitle = englishTitle?.let { repeated.share(displayTitle(it, newTag)) },
                onlyNonEnglishTitles = onlyNonEnglishTitles
            )
        }
    }

    /** Whether a show with these times has no part inside the window. A show without an end runs until the channel's next one. */
    internal fun outsideWindow(start: Long?, stop: Long?, windowStart: Long, windowEnd: Long): Boolean =
        start == null || start >= windowEnd || (stop ?: (start + OPEN_SHOW_MAX_MS)) <= windowStart

    private fun readProgramme(parser: XmlPullParser, windowStart: Long, windowEnd: Long, providerIdentities: ProgrammeIdentityPool, repeated: RepeatedText): EpgProgram? {
        val providerProgramId = parser.getAttributeValue(null, "stalker-id")
        val providerSourceIdentity = providerIdentities.share(parser.getAttributeValue(null, "stalker-source"))
        val start = parseTime(parser.getAttributeValue(null, "start"))
        val stop = parseTime(parser.getAttributeValue(null, "stop"))
        // XMLTV allows a show without an end: it runs until the channel's next one.
        if (outsideWindow(start, stop, windowStart, windowEnd)) {
            skipProgramme(parser)
            return null
        }
        val fields = ShowFields()
        val depth = parser.depth
        var event = parser.next()
        while (!(event == XmlPullParser.END_TAG && parser.depth == depth)) {
            // Another show starting inside this one: this one was never closed (some guides
            // have hundreds of these). It ends here; the parser stays on the new one. Before,
            // every show after it was taken as part of it and lost.
            if (event == XmlPullParser.START_TAG && parser.name == "programme") break
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "title" -> { val lang = parser.getAttributeValue(null, "lang"); fields.title(lang, readText(parser)) }
                    "sub-title" -> fields.subTitle(readText(parser))
                    "desc" -> fields.desc(readText(parser))
                    "category" -> fields.category(readText(parser))
                    "episode-num" -> { val system = parser.getAttributeValue(null, "system"); fields.episode(system, readText(parser)) }
                    "icon" -> { fields.icon = parser.getAttributeValue(null, "src"); skip(parser) }
                    "date" -> fields.date(readText(parser))
                    "credits" -> readCredits(parser, fields.people())
                    // The guide's own "new episode" tag: shown as NEW and used by "new episodes only".
                    "new" -> { fields.newTag = true; skip(parser) }
                    else -> skip(parser)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = parser.next()
        }
        return fields.build(start!!, stop, providerProgramId, providerSourceIdentity, repeated)
    }

    private val isoLanguages = buildSet {
        Locale.getISOLanguages().forEach { code ->
            add(code)
            runCatching { Locale(code).isO3Language }.getOrNull()?.let(::add)
        }
    }
    private val languageTag = Regex("[A-Za-z]{2,3}(?:[-_][A-Za-z0-9]{1,8})*")

    /** A guide names the same one or two languages on every title: each is worked out once. */
    private val titleLanguages = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun titleLanguage(raw: String?): String? {
        if (raw == null) return null
        titleLanguages[raw]?.let { return it.ifEmpty { null } }
        val language = readLanguage(raw)
        // Bounded, in case a guide puts something different on every title.
        if (titleLanguages.size < 64) titleLanguages[raw] = language.orEmpty()
        return language
    }

    private fun readLanguage(raw: String): String? {
        val tag = raw.trim().takeIf { it.isNotEmpty() } ?: return null
        val language = if (languageTag.matches(tag)) tag.takeWhile { it != '-' && it != '_' } else tag
        return normalizeLanguageCode(language)?.takeIf { it in isoLanguages }
    }

    private fun displayTitle(title: String, newTag: Boolean): String {
        val marked = if (newTag && !saysNew(title)) "$title (New)" else title
        return marked
    }

    /** A title that already says it's new (see titleMarks). */
    private val NEW_IN_TITLE = Regex("""^\s*new\s*[:\-–|]|[(\[]\s*new\s*[)\]]""", RegexOption.IGNORE_CASE)

    /**
     * The title already has a NEW mark: "NEW:", "(New)", or small raised letters in any mix of
     * cases ("ᴺᴱᵂ", "ᴺᵉʷ"). Adding " (New)" on top of those showed the mark twice.
     */
    private fun saysNew(title: String): Boolean =
        NEW_IN_TITLE.containsMatchIn(title) || "new" in com.nuvio.tv.livetv.ui.LiveTvSearchBridge.smallWords(title)

    private val yearInParens = Regex("""\((19\d{2}|20\d{2})\)""")

    /** "(1990)" in a title or description. Bare numbers are ignored: too easy to misread. */
    private fun yearIn(text: String?): Int? =
        // Asked of every title and description: most have no bracket, and need no pattern run.
        text?.takeIf { it.indexOf('(') >= 0 }?.let { yearInParens.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    private fun readCredits(parser: XmlPullParser, out: MutableList<String>) {
        val depth = parser.depth
        var event = parser.next()
        while (!(event == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "actor", "director" -> readText(parser).trim().takeIf { it.isNotEmpty() }?.let { out += it }
                    else -> skip(parser)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = parser.next()
        }
    }

    private fun formatEpisode(system: String?, raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (system == "xmltv_ns") {
            val parts = text.split('.')
            val season = parts.getOrNull(0)?.substringBefore('/')?.trim()?.toIntOrNull()
            val ep = parts.getOrNull(1)?.substringBefore('/')?.trim()?.toIntOrNull()
            return when {
                // A year used as the season (news: "S2026 E609") isn't a real episode number.
                season != null && season >= 100 -> null
                season != null && ep != null -> "S${season + 1} E${ep + 1}"
                ep != null -> "E${ep + 1}"
                else -> null
            }
        }
        // Other numbering systems (dd_progid, thetvdb, imdb, crid…) are database ids, not
        // something to show: only the on-screen form (or one without a system) is used.
        if (system != null && system != "onscreen") return null
        return cleanEpisode(text)
    }

    private val episodeSeason = Regex("""(?i)\bS(?:eason)?\s*(\d+)""")

    /**
     * An episode label worth showing ("S2 E5", "Ep. 12", "1x05"), or null for the ids some
     * guides put there instead: long strings of digits ("609178259") and year-based numbers
     * ("S2026E609"), which filled the end of every listing with numbers.
     */
    fun cleanEpisode(raw: String?): String? {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty() || t.length > 24) return null
        val letters = t.count { it.isLetter() }
        val digits = t.count { it.isDigit() }
        if (digits == 0) return t // "Part One", "Finale"
        if (letters == 0 && digits > 4) return null // a plain id
        // Most labels ("S4 E13") have no long number, and need no pattern run (it is asked of
        // every show that has one).
        val run = longestDigitRun(t)
        if (run >= 5) return null // ids with a prefix ("EP012345678")
        // Season numbers that are years (100 and up, so at least three digits together).
        if (run >= 3) episodeSeason.find(t)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it >= 100) return null }
        return t
    }

    private fun longestDigitRun(text: String): Int {
        var longest = 0
        var run = 0
        for (c in text) {
            run = if (c.isDigit()) run + 1 else 0
            if (run > longest) longest = run
        }
        return longest
    }

    private fun readText(parser: XmlPullParser): String {
        // Pull parsers normally return one text event, even for adjacent entity/CDATA tokens.
        // Keep that immutable String directly; build a concatenation only for nested/multi-part text.
        var first: String? = null
        var joined: StringBuilder? = null
        val depth = parser.depth
        var event = parser.next()
        while (!(event == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (event == XmlPullParser.TEXT) {
                val text = parser.text
                val previous = first
                if (previous == null) first = text
                else {
                    val output = joined ?: StringBuilder(previous.length + text.length).append(previous).also { joined = it }
                    output.append(text)
                }
            }
            if (event == XmlPullParser.END_DOCUMENT) break
            event = parser.next()
        }
        return joined?.toString() ?: first.orEmpty()
    }

    /** Skips a show, stopping at the next <programme> if this one was never closed. */
    private fun skipProgramme(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> if (parser.name == "programme") return else depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun skip(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /** Days since 1970-01-01 for a calendar date (UTC), without creating a calendar. */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    /** Parses "YYYYMMDDhhmmss +zzzz" (seconds and offset optional). */
    internal fun parseTime(value: String?): Long? {
        if (value == null) return null
        var begin = 0
        var end = value.length
        while (begin < end && value[begin].isWhitespace()) begin++
        while (end > begin && value[end - 1].isWhitespace()) end--
        var digitsEnd = begin
        while (digitsEnd < end && value[digitsEnd].isDigit()) digitsEnd++
        if (digitsEnd - begin < 12) return null
        // Two timestamps per programme used to create a digit string, six component substrings,
        // and offset substrings. Read the same fields in place instead.
        val year = decimalPair(value, begin) * 100 + decimalPair(value, begin + 2)
        val month = decimalPair(value, begin + 4)
        val day = decimalPair(value, begin + 6)
        val hour = decimalPair(value, begin + 8)
        val minute = decimalPair(value, begin + 10)
        val second = if (digitsEnd - begin >= 14) decimalPair(value, begin + 12) else 0
        if (month !in 1..12 || day !in 1..31) return null
        var ms = (daysFromCivil(year, month, day) * 86_400L + hour * 3_600L + minute * 60L + second) * 1_000L
        var offset = digitsEnd
        while (offset < end && value[offset].isWhitespace()) offset++
        if (end - offset >= 5 && (value[offset] == '+' || value[offset] == '-')) {
            val sign = if (value[offset] == '-') -1 else 1
            val oh = signedPairOrZero(value, offset + 1)
            // Some guides write the offset with a colon ("+05:30").
            val minutesAt = if (value[offset + 3] == ':' && end - offset >= 6) offset + 4 else offset + 3
            val om = signedPairOrZero(value, minutesAt)
            ms -= sign * (oh * 3_600_000L + om * 60_000L)
        }
        return ms
    }

    private fun decimalDigit(c: Char): Int = if (c in '0'..'9') c - '0' else Character.digit(c, 10)

    /** The caller has already checked that both characters are decimal digits. */
    private fun decimalPair(value: String, at: Int): Int = decimalDigit(value[at]) * 10 + decimalDigit(value[at + 1])

    /** Match the former two-character toIntOrNull fallback, including malformed signed offsets. */
    private fun signedPairOrZero(value: String, at: Int): Int {
        val first = value[at]
        val second = decimalDigit(value[at + 1])
        if (second < 0) return 0
        if (first == '+' || first == '-') return if (first == '-') -second else second
        val leading = decimalDigit(first)
        return if (leading < 0) 0 else leading * 10 + second
    }
}
