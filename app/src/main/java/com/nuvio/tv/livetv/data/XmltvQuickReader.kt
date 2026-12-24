package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.InputStream

/**
 * Reads the tidy stretches of a guide straight from its bytes, several times quicker than the
 * XML parser on a TV box, and leaves everything else to that parser:
 *
 *  - A show or channel with something unusual inside it (a stray "&", a note, a line break in a
 *    tag) is given to the XML parser on its own, and reading carries on here after it.
 *  - Where the guide's shape can't be followed for certain (a tag that is never closed, a file
 *    that isn't UTF-8, a cut off download), the rest of the guide is handed to the XML parser.
 *  - The end of the guide always is, so a guide's last lines and any error are judged by the one
 *    parser that has always judged them.
 *
 * [run] returns what the XML parser must still read. Nothing here decides what a show looks like:
 * the fields go through the same [XmltvParser.ShowFields] and [XmltvParser.Reading].
 */
internal class XmltvQuickReader(
    private val input: InputStream,
    blockSize: Int,
    private val reading: XmltvParser.Reading
) {
    /** More bytes are needed before this part can be read: it is started again once they are there. */
    private object NeedMore : RuntimeException(null, null, false, false)
    /** The guide's shape can't be followed from here: the XML parser takes over. */
    private object Doubt : RuntimeException(null, null, false, false)
    /** Something unusual inside one show or channel: the XML parser reads just that one. */
    private object Odd : RuntimeException(null, null, false, false)
    /** The tag that closes the whole guide is next. */
    private object End : RuntimeException(null, null, false, false)

    private var buf = ByteArray(if (blockSize > 0) blockSize else DEFAULT_BLOCK)
    private var end = 0
    private var eof = false
    private var failure: IOException? = null
    /** Line breaks in the bytes already dropped from [buf]. */
    private var lines = 0
    /** Open tags around the place being read, outermost first. Shows and channels are never in it. */
    private val open = ArrayList<String>()
    private var rootSeen = false
    private var doctype: ByteArray? = null
    private var careful = 0
    private var quick = 0

    private var chars = CharArray(256)
    private val repeatedBytes = arrayOfNulls<ByteArray>(REPEATED_SLOTS)
    private val repeatedText = arrayOfNulls<String>(REPEATED_SLOTS)
    private val fields = XmltvParser.ShowFields()

    // The tag last read by [tag].
    private var nameStart = 0
    private var nameEnd = 0
    private var selfClosing = false
    private var tagOdd = false
    private var attrCount = 0
    private var attrs = IntArray(4 * 8)

    // Names of the tags open inside the element [skim] is stepping over.
    private var inner = IntArray(2 * 16)

    /** After [text]: where the element's closing tag ends. */
    private var after = 0

    fun run(): InputStream {
        fill()
        var at = 0
        if (end >= 3 && buf[0] == 0xEF.toByte() && buf[1] == 0xBB.toByte() && buf[2] == 0xBF.toByte()) at = 3
        // Two- and four-byte letters (UTF-16, UTF-32) start with a zero or a byte-order mark.
        for (i in 0 until minOf(4, end)) if (buf[i].toInt() == 0 || buf[i] == 0xFE.toByte() || buf[i] == 0xFF.toByte()) return whole()
        val first = at
        while (true) {
            try {
                if (careful > MANY_CAREFUL && careful > quick) throw Doubt
                at = next(at, first)
            } catch (_: NeedMore) {
                val start = makeRoom(at)
                if (start < 0) return if (rootSeen) rest(at, true) else whole()
                at = start
            } catch (_: Doubt) {
                return if (rootSeen) rest(at, true) else whole()
            } catch (_: End) {
                return rest(at, false)
            }
        }
    }

    // ---- The guide's outer level -------------------------------------------------------------

    /** Reads one piece of the guide's outer level starting at [at]; returns where the next one starts. */
    private fun next(at: Int, first: Int): Int {
        var i = at
        while (i < end && buf[i] != LT) {
            // Checked as its own piece, so the bytes it needs can be waited for.
            if (buf[i] == AMP) { if (i > at) return i; numbered(i) }
            i++
        }
        if (!rootSeen) for (k in at until i) if (!isSpace(buf[k].toInt())) throw Doubt
        if (i == end) {
            // Words between tags mean nothing at this level, so they can be left behind in parts.
            if (i > at && !eof) return i
            throw if (eof) Doubt else NeedMore
        }
        when (byteAt(i + 1)) {
            '?'.code -> {
                // The line that names the guide's letters: only at the very start, where the XML
                // parser takes anything of this kind for it, and only UTF-8.
                if (targetIsXml(i) || i == first) {
                    if (i != first || lines != 0 || rootSeen) throw Doubt
                    val close = find(i + 2, PI_END)
                    if (!utf8Declared(i, close)) throw Doubt
                    return close + 2
                }
                return find(i + 2, PI_END) + 2
            }
            '!'.code -> {
                if (startsWith(i, COMMENT)) return find(i + 4, COMMENT_END) + 3
                if (startsWith(i, CDATA)) { if (!rootSeen) throw Doubt; return find(i + 9, CDATA_END) + 3 }
                if (startsWith(i, DOCTYPE) && !rootSeen && doctype == null) return keepDoctype(i)
                throw Doubt
            }
            '/'.code -> {
                val close = endTag(i)
                if (open.isEmpty() || !nameIs(open[open.size - 1])) throw Doubt
                // The guide's last tag is the XML parser's: what follows it, and whether the guide
                // ended properly, is for that parser to say.
                if (open.size == 1) throw End
                open.removeAt(open.size - 1)
                return close
            }
        }
        val body = tag(i)
        if (!rootSeen) {
            if (selfClosing || nameIs(CHANNEL) || nameIs(PROGRAMME)) throw Doubt
            open.add(name())
            rootSeen = true
            return body
        }
        if (nameIs(PROGRAMME)) return show(i, body)
        if (nameIs(CHANNEL)) return channel(i, body)
        if (!selfClosing) open.add(name())
        return body
    }

    private fun keepDoctype(i: Int): Int {
        var j = i + DOCTYPE.size
        while (true) {
            val c = byteAt(j)
            if (c == '['.code || c == '<'.code) throw Doubt
            if (c == '"'.code || c == '\''.code) { j++; while (byteAt(j) != c) j++ }
            if (c == '>'.code) break
            j++
        }
        if (j - i > 512) throw Doubt
        doctype = ByteArray(j + 1 - i) { k -> buf[i + k].let { if (it == NL || it == CR) ' '.code.toByte() else it } }
        return j + 1
    }

    private fun targetIsXml(i: Int): Boolean {
        val a = byteAt(i + 2) or 0x20; val b = byteAt(i + 3) or 0x20; val c = byteAt(i + 4) or 0x20
        // Anything that starts this way: the XML parser looks for the line that names the
        // guide's letters by its first bytes alone.
        return a == 'x'.code && b == 'm'.code && c == 'l'.code
    }

    /** `<?xml … ?>` from [i] to [close]: true when it is written the usual way and names no letters, or UTF-8. */
    private fun utf8Declared(i: Int, close: Int): Boolean =
        XML_LINE.matches(String(buf, i, close - i, Charsets.ISO_8859_1))

    // ---- Shows -------------------------------------------------------------------------------

    /** A show whose first tag (just read by [tag]) starts at [from] and ends before [body]. */
    private fun show(from: Int, body: Int): Int {
        val self = selfClosing
        var odd = tagOdd || sameAttributeTwice()
        var channelId: String? = null
        var startText: String? = null
        var stopText: String? = null
        var programId: String? = null
        var source: String? = null
        if (!odd) try {
            channelId = attribute(A_CHANNEL); startText = attribute(A_START); stopText = attribute(A_STOP)
            programId = attribute(A_STALKER_ID); source = attribute(A_STALKER_SOURCE)
        } catch (_: Odd) { odd = true }
        if (odd) {
            val stop = if (self) body else skim(body, from + 1, from + 1 + PROGRAMME.size, SHOWS_NOWHERE)
            carefulShow(from, stop)
            return stop
        }
        if (!reading.wants(channelId)) {
            val stop = if (self) body else skim(body, from + 1, from + 1 + PROGRAMME.size, SHOWS_NOWHERE)
            reading.count?.let { it.passedOver++ }
            return stop
        }
        val sharedSource = reading.providerIdentities.share(source)
        val start = XmltvParser.parseTime(startText)
        val stop = XmltvParser.parseTime(stopText)
        if (XmltvParser.outsideWindow(start, stop, reading.windowStartMs, reading.windowEndMs)) {
            val stopAt = if (self) body else skim(body, from + 1, from + 1 + PROGRAMME.size, SHOWS_NOWHERE)
            reading.count?.let { it.passedOver++ }
            return stopAt
        }
        fields.clear()
        val stopAt = if (self) body else try { showParts(body) } catch (_: Odd) {
            val stopAt = skim(body, from + 1, from + 1 + PROGRAMME.size, SHOWS_DEEPER)
            carefulShow(from, stopAt)
            return stopAt
        }
        val program = fields.build(start!!, stop, programId, sharedSource, reading.repeated)
        quick++
        reading.count?.let { it.quick++ }
        reading.showRead(channelId!!, program)
        return stopAt
    }

    /** The parts inside a show, from [body] on. Returns where the show's closing tag ends. */
    private fun showParts(body: Int): Int {
        var j = body
        while (true) {
            j = toTag(j)
            when (byteAt(j + 1)) {
                '/'.code -> { val close = endTag(j); if (!nameIs(PROGRAMME)) throw Doubt; return close }
                '!'.code, '?'.code -> { j = aside(j); continue }
            }
            val inside = tag(j)
            val s = nameStart; val e = nameEnd; val self = selfClosing
            when {
                // A show starting inside this one: this one was never closed.
                nameIs(PROGRAMME) -> throw Doubt
                nameIs(TITLE) -> { val lang = partAttribute(A_LANG); fields.title(lang, if (self) "" else text(inside, s, e)); j = if (self) inside else after }
                nameIs(DESC) -> { fields.desc(if (self) "" else text(inside, s, e, comesRound = false)); j = if (self) inside else after }
                nameIs(SUB_TITLE) -> { fields.subTitle(if (self) "" else text(inside, s, e, comesRound = false)); j = if (self) inside else after }
                nameIs(CATEGORY) -> { fields.category(if (self) "" else text(inside, s, e)); j = if (self) inside else after }
                nameIs(DATE) -> { fields.date(if (self) "" else text(inside, s, e)); j = if (self) inside else after }
                nameIs(EPISODE) -> { val system = partAttribute(A_SYSTEM); fields.episode(system, if (self) "" else text(inside, s, e)); j = if (self) inside else after }
                nameIs(ICON) -> { fields.icon = partAttribute(A_SRC); j = if (self) inside else skim(inside, s, e, SHOWS_ANYWHERE) }
                nameIs(NEW) -> { fields.newTag = true; j = if (self) inside else skim(inside, s, e, SHOWS_ANYWHERE) }
                nameIs(CREDITS) -> j = if (self) inside else credits(inside, fields.people())
                else -> j = if (self) inside else skim(inside, s, e, SHOWS_ANYWHERE)
            }
        }
    }

    private fun credits(body: Int, people: MutableList<String>): Int {
        var j = body
        while (true) {
            j = toTag(j)
            when (byteAt(j + 1)) {
                '/'.code -> { val close = endTag(j); if (!nameIs(CREDITS)) throw Doubt; return close }
                '!'.code, '?'.code -> { j = aside(j); continue }
            }
            val inside = tag(j)
            val s = nameStart; val e = nameEnd; val self = selfClosing
            if (nameIs(ACTOR) || nameIs(DIRECTOR)) {
                val name = if (self) "" else text(inside, s, e).trim()
                if (name.isNotEmpty()) people += name
                j = if (self) inside else after
            } else {
                j = if (self) inside else skim(inside, s, e, SHOWS_ANYWHERE)
            }
        }
    }

    // ---- Channels ----------------------------------------------------------------------------

    private fun channel(from: Int, body: Int): Int {
        val self = selfClosing
        val stop: Int
        val read: XmltvChannel?
        try {
            if (tagOdd || sameAttributeTwice()) throw Odd
            val id = attribute(A_ID)
            if (id == null) {
                stop = if (self) body else skim(body, from + 1, from + 1 + CHANNEL.size, SHOWS_ANYWHERE)
                read = null
            } else {
                val names = ArrayList<String>()
                var icon: String? = null
                var j = body
                if (!self) while (true) {
                    j = toTag(j)
                    when (byteAt(j + 1)) {
                        '/'.code -> { val close = endTag(j); if (!nameIs(CHANNEL)) throw Doubt; j = close; break }
                        '!'.code, '?'.code -> { j = aside(j); continue }
                    }
                    val inside = tag(j)
                    val s = nameStart; val e = nameEnd; val selfPart = selfClosing
                    when {
                        nameIs(DISPLAY_NAME) -> {
                            val name = if (selfPart) "" else text(inside, s, e)
                            if (name.isNotBlank()) names.add(name.trim())
                            j = if (selfPart) inside else after
                        }
                        nameIs(ICON) -> { icon = partAttribute(A_SRC); j = if (selfPart) inside else skim(inside, s, e, SHOWS_ANYWHERE) }
                        else -> j = if (selfPart) inside else skim(inside, s, e, SHOWS_ANYWHERE)
                    }
                }
                stop = j
                read = XmltvChannel(id, names, icon)
            }
        } catch (_: Odd) {
            val stopAt = if (self) body else skim(body, from + 1, from + 1 + CHANNEL.size, SHOWS_ANYWHERE)
            val channel = carefully(from, stopAt, "channel") { parser -> XmltvParser.readChannel(parser) }
            careful++
            channel?.let(reading::channelRead)
            return stopAt
        }
        quick++
        read?.let(reading::channelRead)
        return stop
    }

    // ---- One show or channel through the XML parser ------------------------------------------

    private fun carefulShow(from: Int, to: Int) {
        // The parser's reading of the show is kept only once it is known to agree with where
        // the show ends here.
        var channelId: String? = null
        var program: EpgProgram? = null
        carefully(from, to, "programme") { parser ->
            channelId = parser.getAttributeValue(null, "channel")
            if (reading.wants(channelId)) program = XmltvParser.readWantedShow(parser, reading) else XmltvParser.skipShow(parser)
        }
        careful++
        program?.let {
            reading.count?.let { count -> count.careful++ }
            reading.showRead(channelId!!, it)
        }
    }

    /**
     * Gives the XML parser the bytes [from]..[to] (one whole show or channel, by this reader's
     * count) inside a guide of their own. Unless the parser sees exactly one such element there,
     * the two disagree about the guide's shape, and the parser takes the rest of the guide.
     */
    private fun <T> carefully(from: Int, to: Int, name: String, work: (XmlPullParser) -> T): T {
        val result: T
        try {
            val parser = oneElementParser(from, to)
            if (parser.next() != XmlPullParser.START_TAG || parser.name != "tv") throw Doubt
            if (parser.next() != XmlPullParser.START_TAG || parser.name != name || parser.depth != 2) throw Doubt
            result = work(parser)
            if (parser.eventType != XmlPullParser.END_TAG || parser.name != name || parser.depth != 2) throw Doubt
            if (parser.next() != XmlPullParser.END_TAG || parser.name != "tv" || parser.depth != 1) throw Doubt
            if (parser.next() != XmlPullParser.END_DOCUMENT) throw Doubt
        } catch (e: Doubt) {
            throw e
        } catch (_: Exception) {
            throw Doubt
        }
        return result
    }

    // One parser serves every element read this way. A new one each time cost about 20 KB of
    // buffers per show, which made a guide with many unusual shows slower than it is today.
    private var oneParser: XmlPullParser? = null
    private var oneBytes = ByteArray(4096)
    private var oneChars = CharArray(4096)
    private val oneDecoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)

    /** The parser, about to read [doctype], `<tv>`, the bytes [from]..[to] and `</tv>`, decoded as a stream of UTF-8 is. */
    private fun oneElementParser(from: Int, to: Int): XmlPullParser {
        val head = doctype?.size ?: 0
        val size = head + TV_OPEN.size + (to - from) + TV_CLOSE.size
        if (oneBytes.size < size) oneBytes = ByteArray(size + size / 2)
        if (oneChars.size < size) oneChars = CharArray(size + size / 2)
        var at = 0
        doctype?.let { System.arraycopy(it, 0, oneBytes, 0, head); at = head }
        System.arraycopy(TV_OPEN, 0, oneBytes, at, TV_OPEN.size); at += TV_OPEN.size
        System.arraycopy(buf, from, oneBytes, at, to - from); at += to - from
        System.arraycopy(TV_CLOSE, 0, oneBytes, at, TV_CLOSE.size)
        val out = java.nio.CharBuffer.wrap(oneChars)
        oneDecoder.reset()
        oneDecoder.decode(java.nio.ByteBuffer.wrap(oneBytes, 0, size), out, true)
        oneDecoder.flush(out)
        val parser = oneParser ?: XmltvParser.newParser().also { oneParser = it }
        parser.setInput(java.io.CharArrayReader(oneChars, 0, out.position()))
        return parser
    }

    // ---- Tags and text -----------------------------------------------------------------------

    private fun byteAt(i: Int): Int {
        if (i >= end) throw if (eof) Doubt else NeedMore
        return buf[i].toInt()
    }

    /** Where [mark] next appears at or after [from]. */
    private fun find(from: Int, mark: ByteArray): Int {
        var i = from
        val first = mark[0]
        outer@ while (true) {
            if (i + mark.size > end) throw if (eof) Doubt else NeedMore
            if (buf[i] == first) {
                for (k in 1 until mark.size) if (buf[i + k] != mark[k]) { i++; continue@outer }
                return i
            }
            i++
        }
    }

    private fun startsWith(i: Int, mark: ByteArray): Boolean {
        for (k in mark.indices) if (byteAt(i + k) != mark[k].toInt()) return false
        return true
    }

    /** A note, raw text or an instruction between tags: returns where it ends. */
    private fun aside(i: Int): Int {
        if (byteAt(i + 1) == '?'.code) {
            if (targetIsXml(i)) throw Doubt
            return find(i + 2, PI_END) + 2
        }
        if (startsWith(i, COMMENT)) return find(i + 4, COMMENT_END) + 3
        if (startsWith(i, CDATA)) return find(i + 9, CDATA_END) + 3
        throw Doubt
    }

    /** The next "<" at or after [from]. */
    private fun toTag(from: Int): Int {
        var j = from
        while (true) {
            val c = byteAt(j)
            if (c == LT.toInt()) return j
            if (c == '&'.code) numbered(j)
            j++
        }
    }

    /**
     * The "&" at [i]: a numbered letter ("&#233;") that isn't a real letter's number stops the
     * XML parser wherever it stands, even in a show that isn't kept. So such a guide is its to read.
     */
    private fun numbered(i: Int) {
        if (byteAt(i + 1) != '#'.code) return
        val hex = byteAt(i + 2) == 'x'.code
        var j = i + (if (hex) 3 else 2)
        var code = 0
        var digits = 0
        while (true) {
            val c = byteAt(j)
            if (c == ';'.code) break
            val digit = if (c in '0'.code..'9'.code) c - '0'.code else if (hex && (c or 0x20) in 'a'.code..'f'.code) (c or 0x20) - 'a'.code + 10 else throw Doubt
            code = code * (if (hex) 16 else 10) + digit
            if (++digits > 7) throw Doubt
            j++
        }
        if (digits == 0 || code > 0x10FFFF || code in 0xD800..0xDFFF) throw Doubt
    }

    private fun isSpace(c: Int) = c == ' '.code || c == '\n'.code || c == '\t'.code || c == '\r'.code

    private fun isNameStart(c: Int) = (c or 0x20) in 'a'.code..'z'.code || c == '_'.code
    private fun isNamePart(c: Int) = (c or 0x20) in 'a'.code..'z'.code || c in '0'.code..'9'.code || c == '_'.code || c == '-'.code || c == '.'.code || c == ':'.code

    /**
     * Reads the opening tag at [i] into [nameStart], [nameEnd], [selfClosing] and the attributes;
     * returns where it ends. Only tags written the plain way are followed.
     */
    private fun tag(i: Int): Int {
        var j = i + 1
        if (!isNameStart(byteAt(j))) throw Doubt
        nameStart = j
        while (isNamePart(byteAt(j))) j++
        nameEnd = j
        attrCount = 0
        tagOdd = false
        while (true) {
            var c = byteAt(j)
            var spaced = false
            while (isSpace(c)) { j++; c = byteAt(j); spaced = true }
            if (c == '>'.code) { selfClosing = false; return j + 1 }
            if (c == '/'.code) { if (byteAt(j + 1) != '>'.code) throw Doubt; selfClosing = true; return j + 2 }
            if (!spaced || !isNameStart(c)) throw Doubt
            val ns = j
            while (isNamePart(byteAt(j))) j++
            val ne = j
            while (isSpace(byteAt(j))) j++
            if (byteAt(j) != '='.code) throw Doubt
            j++
            while (isSpace(byteAt(j))) j++
            val quote = byteAt(j)
            if (quote != '"'.code && quote != '\''.code) throw Doubt
            j++
            val vs = j
            while (true) {
                c = byteAt(j)
                if (c == quote) break
                if (c == '<'.code || c in 0..0x1F) tagOdd = true
                if (c == '&'.code) numbered(j)
                j++
            }
            if (attrCount * 4 == attrs.size) attrs = attrs.copyOf(attrs.size * 2)
            val a = attrCount * 4
            attrs[a] = ns; attrs[a + 1] = ne; attrs[a + 2] = vs; attrs[a + 3] = j
            attrCount++
            j++
        }
    }

    /** Reads the closing tag at [i] (its name into [nameStart], [nameEnd]); returns where it ends. */
    private fun endTag(i: Int): Int {
        var j = i + 2
        if (!isNameStart(byteAt(j))) throw Doubt
        nameStart = j
        while (isNamePart(byteAt(j))) j++
        nameEnd = j
        while (isSpace(byteAt(j))) j++
        if (byteAt(j) != '>'.code) throw Doubt
        return j + 1
    }

    private fun nameIs(name: ByteArray): Boolean {
        if (nameEnd - nameStart != name.size) return false
        for (k in name.indices) if (buf[nameStart + k] != name[k]) return false
        return true
    }

    private fun nameIs(name: String): Boolean {
        if (nameEnd - nameStart != name.length) return false
        for (k in name.indices) if (buf[nameStart + k].toInt() != name[k].code) return false
        return true
    }

    private fun name() = String(buf, nameStart, nameEnd - nameStart, Charsets.ISO_8859_1)

    private fun sameBytes(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Boolean {
        if (aEnd - aStart != bEnd - bStart) return false
        for (k in 0 until aEnd - aStart) if (buf[aStart + k] != buf[bStart + k]) return false
        return true
    }

    private fun sameAttributeTwice(): Boolean {
        for (a in 1 until attrCount) for (b in 0 until a) {
            if (sameBytes(attrs[a * 4], attrs[a * 4 + 1], attrs[b * 4], attrs[b * 4 + 1])) return true
        }
        return false
    }

    /** The value of the last read tag's attribute [name], or null without one. */
    private fun attribute(name: ByteArray): String? {
        for (a in 0 until attrCount) {
            val s = attrs[a * 4]
            if (attrs[a * 4 + 1] - s != name.size) continue
            var same = true
            for (k in name.indices) if (buf[s + k] != name[k]) { same = false; break }
            if (same) return repeated(attrs[a * 4 + 2], attrs[a * 4 + 3])
        }
        return null
    }

    /** [attribute] for a tag inside a show or channel, where the whole tag has to be plain. */
    private fun partAttribute(name: ByteArray): String? {
        if (tagOdd || sameAttributeTwice()) throw Odd
        return attribute(name)
    }

    /**
     * The words of an element that holds only words, from [body] to its closing tag (whose end
     * goes to [after]). Anything else in there (a tag, a note, raw text) is [Odd].
     */
    private fun text(body: Int, nameS: Int, nameE: Int, comesRound: Boolean = true): String {
        var j = body
        while (byteAt(j) != LT.toInt()) j++
        if (byteAt(j + 1) != '/'.code) throw Odd
        val close = endTag(j)
        if (!sameBytes(nameStart, nameEnd, nameS, nameE)) throw Doubt
        after = close
        return if (comesRound) repeated(body, j) else decode(body, j)
    }

    /**
     * [decode] for the short values that come round again and again in a guide (titles, channel
     * ids, times, categories): the same bytes give the text made for them last time, so most
     * shows need no new text for these at all. Making and clearing away that text was a good
     * part of the reading time on a TV box.
     */
    private fun repeated(from: Int, to: Int): String {
        val length = to - from
        if (length > LONGEST_REPEATED) return decode(from, to)
        var hash = length
        for (k in from until to) hash = hash * 31 + buf[k]
        val slot = (hash xor (hash ushr 15)) and (REPEATED_SLOTS - 1)
        val key = repeatedBytes[slot]
        if (key != null && key.size == length) {
            var same = true
            for (k in 0 until length) if (key[k] != buf[from + k]) { same = false; break }
            if (same) return repeatedText[slot]!!
        }
        val text = decode(from, to)
        repeatedBytes[slot] = buf.copyOfRange(from, to)
        repeatedText[slot] = text
        return text
    }

    /** The bytes [from]..[to] as text, for what both readers are sure to read alike; else [Odd]. */
    private fun decode(from: Int, to: Int): String {
        if (chars.size < to - from) chars = CharArray(maxOf(to - from, chars.size * 2))
        val out = chars
        var n = 0
        var k = from
        while (k < to) {
            val b = buf[k].toInt()
            if (b >= 0x20) {
                if (b != '&'.code) { out[n++] = b.toChar(); k++; continue }
                // The five named marks, and numbered letters.
                var semi = k + 1
                while (semi < to && semi - k <= 9 && buf[semi] != SEMI) semi++
                if (semi >= to || buf[semi] != SEMI) throw Odd
                val length = semi - k - 1
                val c1 = buf[k + 1].toInt()
                var code = -1
                if (c1 == '#'.code) {
                    val hex = length >= 2 && buf[k + 2].toInt() == 'x'.code
                    var d = k + (if (hex) 3 else 2)
                    if (d == semi) throw Odd
                    code = 0
                    while (d < semi) {
                        val digit = Character.digit(buf[d].toInt().toChar(), if (hex) 16 else 10)
                        if (digit < 0 || buf[d] < 0) throw Odd
                        code = code * (if (hex) 16 else 10) + digit
                        d++
                    }
                    if (code < 0x20 || code in 0x7F..0x9F || code in 0xD800..0xDFFF || code > 0x10FFFF) throw Odd
                } else if (length == 3 && c1 == 'a'.code && buf[k + 2].toInt() == 'm'.code && buf[k + 3].toInt() == 'p'.code) code = '&'.code
                else if (length == 2 && c1 == 'l'.code && buf[k + 2].toInt() == 't'.code) code = '<'.code
                else if (length == 2 && c1 == 'g'.code && buf[k + 2].toInt() == 't'.code) code = '>'.code
                else if (length == 4 && c1 == 'q'.code && buf[k + 2].toInt() == 'u'.code && buf[k + 3].toInt() == 'o'.code && buf[k + 4].toInt() == 't'.code) code = '"'.code
                else if (length == 4 && c1 == 'a'.code && buf[k + 2].toInt() == 'p'.code && buf[k + 3].toInt() == 'o'.code && buf[k + 4].toInt() == 's'.code) code = '\''.code
                if (code < 0) throw Odd
                if (code < 0x10000) out[n++] = code.toChar()
                else { out[n++] = Character.highSurrogate(code); out[n++] = Character.lowSurrogate(code) }
                k = semi + 1
            } else if (b >= 0) {
                // A line break or tab stays as it is. A carriage return or anything stranger is
                // left to the XML parser.
                if (b != '\n'.code && b != '\t'.code) throw Odd
                out[n++] = b.toChar(); k++
            } else {
                // Letters of two to four bytes, checked strictly: anything wrong is left to the
                // XML parser, whose way of patching bad bytes this reader does not copy.
                val u = b and 0xFF
                val need = when { u in 0xC2..0xDF -> 1; u in 0xE0..0xEF -> 2; u in 0xF0..0xF4 -> 3; else -> throw Odd }
                if (k + need >= to) throw Odd
                val b1 = buf[k + 1].toInt() and 0xFF
                if (b1 and 0xC0 != 0x80) throw Odd
                if (need == 1) { out[n++] = (((u and 0x1F) shl 6) or (b1 and 0x3F)).toChar(); k += 2; continue }
                val b2 = buf[k + 2].toInt() and 0xFF
                if (b2 and 0xC0 != 0x80) throw Odd
                if (need == 2) {
                    if ((u == 0xE0 && b1 < 0xA0) || (u == 0xED && b1 > 0x9F)) throw Odd
                    out[n++] = (((u and 0x0F) shl 12) or ((b1 and 0x3F) shl 6) or (b2 and 0x3F)).toChar(); k += 3; continue
                }
                val b3 = buf[k + 3].toInt() and 0xFF
                if (b3 and 0xC0 != 0x80) throw Odd
                if ((u == 0xF0 && b1 < 0x90) || (u == 0xF4 && b1 > 0x8F)) throw Odd
                val code = ((u and 0x07) shl 18) or ((b1 and 0x3F) shl 12) or ((b2 and 0x3F) shl 6) or (b3 and 0x3F)
                out[n++] = Character.highSurrogate(code); out[n++] = Character.lowSurrogate(code); k += 4
            }
        }
        return String(out, 0, n)
    }

    /**
     * Steps over the inside of an element whose name is at [nameS]..[nameE], from [body] to the
     * end of its closing tag, checking only that every tag in it is closed in order. [shows]
     * says where a show's first tag may appear in it without the XML parser treating it as the
     * start of the next show.
     */
    private fun skim(body: Int, nameS: Int, nameE: Int, shows: Int): Int {
        var depth = 0
        var j = body
        while (true) {
            j = toTag(j)
            when (byteAt(j + 1)) {
                '/'.code -> {
                    val close = endTag(j)
                    if (depth == 0) {
                        if (!sameBytes(nameStart, nameEnd, nameS, nameE)) throw Doubt
                        return close
                    }
                    depth--
                    if (!sameBytes(nameStart, nameEnd, inner[depth * 2], inner[depth * 2 + 1])) throw Doubt
                    j = close
                }
                '!'.code, '?'.code -> j = aside(j)
                else -> {
                    j = tag(j)
                    if (nameIs(PROGRAMME) && (shows == SHOWS_NOWHERE || (shows == SHOWS_DEEPER && depth == 0))) throw Doubt
                    if (!selfClosing) {
                        if (depth * 2 == inner.size) { if (depth >= 64) throw Doubt; inner = inner.copyOf(inner.size * 2) }
                        inner[depth * 2] = nameStart; inner[depth * 2 + 1] = nameEnd
                        depth++
                    }
                }
            }
        }
    }

    // ---- Bytes in, and the rest out ----------------------------------------------------------

    private fun fill() {
        try {
            while (end < buf.size && !eof) {
                val n = input.read(buf, end, buf.size - end)
                if (n < 0) eof = true else end += n
            }
        } catch (e: IOException) {
            // The XML parser meets the failure where the bytes run out, as it always has.
            failure = e
            eof = true
        }
    }

    /**
     * Makes room for the piece that starts at [at] and didn't fit, and reads more. Returns where
     * that piece starts now, or -1 when it is too long to hold.
     */
    private fun makeRoom(at: Int): Int {
        var start = at
        // Before the guide's first tag nothing is dropped: the whole guide may still go to the
        // XML parser from its first byte.
        if (rootSeen && at > 0) {
            lines += lineBreaks(at)
            System.arraycopy(buf, at, buf, 0, end - at)
            end -= at
            start = 0
        } else if (end == buf.size) {
            if (buf.size >= LONGEST_PIECE) return -1
            buf = buf.copyOf(buf.size * 2)
        }
        fill()
        return start
    }

    private fun lineBreaks(to: Int): Int {
        var n = 0
        val b = buf
        for (i in 0 until to) if (b[i] == NL) n++
        return n
    }

    /** The whole guide, for the XML parser to read from its first byte. */
    private fun whole(): InputStream {
        reading.count?.handedOver = true
        return Rest(null, EMPTY, 0, buf, 0, end, EMPTY, input, failure)
    }

    /**
     * The guide from [at] on, for the XML parser: behind the tags that are open there, and as
     * many line breaks as came before, so the lines it counts are the guide's own.
     */
    private fun rest(at: Int, doubt: Boolean): InputStream {
        if (doubt) reading.count?.handedOver = true
        val tags = open.joinToString("") { "<$it>" }.toByteArray(Charsets.ISO_8859_1)
        return Rest(doctype, tags, lines + lineBreaks(at), buf, at, end, EMPTY, input, failure)
    }

    /** [doctype], [tags], [lineBreaks] line breaks, [bytes] from [from] to [to], [tail], then [more]; [failure] where the bytes run out. */
    private class Rest(
        doctype: ByteArray?,
        tags: ByteArray,
        private var lineBreaks: Int,
        private val bytes: ByteArray,
        private var from: Int,
        private val to: Int,
        private val tail: ByteArray,
        private val more: InputStream?,
        private var failure: IOException?
    ) : InputStream() {
        private val head = if (doctype == null) tags else doctype + tags
        private var headAt = 0
        private var tailAt = 0
        private val one = ByteArray(1)

        override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (headAt < head.size) {
                val n = minOf(len, head.size - headAt)
                System.arraycopy(head, headAt, b, off, n); headAt += n
                return n
            }
            if (lineBreaks > 0) {
                val n = minOf(len, lineBreaks)
                java.util.Arrays.fill(b, off, off + n, NL); lineBreaks -= n
                return n
            }
            if (from < to) {
                val n = minOf(len, to - from)
                System.arraycopy(bytes, from, b, off, n); from += n
                return n
            }
            if (tailAt < tail.size) {
                val n = minOf(len, tail.size - tailAt)
                System.arraycopy(tail, tailAt, b, off, n); tailAt += n
                return n
            }
            failure?.let { failure = null; throw it }
            return more?.read(b, off, len) ?: -1
        }

        override fun close() { more?.close() }
    }

    private companion object {
        const val DEFAULT_BLOCK = 1 shl 18
        /** A single show or channel longer than this is left to the XML parser. */
        const val LONGEST_PIECE = 1 shl 24
        /** With this many unusual shows, and more of them than tidy ones, the XML parser reads the rest in one go. */
        const val MANY_CAREFUL = 2000
        const val REPEATED_SLOTS = 1 shl 15
        const val LONGEST_REPEATED = 96

        const val LT = '<'.code.toByte()
        const val NL = '\n'.code.toByte()
        const val CR = '\r'.code.toByte()
        const val SEMI = ';'.code.toByte()
        const val AMP = '&'.code.toByte()

        /** Where a show's first tag may appear inside what [skim] steps over. */
        const val SHOWS_NOWHERE = 0
        const val SHOWS_DEEPER = 1
        const val SHOWS_ANYWHERE = 2

        fun bytes(text: String) = text.toByteArray(Charsets.ISO_8859_1)
        val EMPTY = ByteArray(0)
        val XML_LINE = Regex("""<\?xml\s+version\s*=\s*(["'])1\.[01]\1(\s+encoding\s*=\s*(["'])[uU][tT][fF]-8\3)?(\s+standalone\s*=\s*(["'])(yes|no)\5)?\s*""")
        val TV_OPEN = bytes("<tv>")
        val TV_CLOSE = bytes("</tv>")
        val PI_END = bytes("?>")
        val COMMENT = bytes("<!--")
        val COMMENT_END = bytes("-->")
        val CDATA = bytes("<![CDATA[")
        val CDATA_END = bytes("]]>")
        val DOCTYPE = bytes("<!DOCTYPE")
        val PROGRAMME = bytes("programme") // XMLTV's element name: keep this spelling
        val CHANNEL = bytes("channel")
        val TITLE = bytes("title")
        val DESC = bytes("desc")
        val SUB_TITLE = bytes("sub-title")
        val CATEGORY = bytes("category")
        val DATE = bytes("date")
        val EPISODE = bytes("episode-num")
        val ICON = bytes("icon")
        val NEW = bytes("new")
        val CREDITS = bytes("credits")
        val ACTOR = bytes("actor")
        val DIRECTOR = bytes("director")
        val DISPLAY_NAME = bytes("display-name")
        val A_CHANNEL = bytes("channel")
        val A_START = bytes("start")
        val A_STOP = bytes("stop")
        val A_STALKER_ID = bytes("stalker-id")
        val A_STALKER_SOURCE = bytes("stalker-source")
        val A_LANG = bytes("lang")
        val A_SYSTEM = bytes("system")
        val A_SRC = bytes("src")
        val A_ID = bytes("id")
    }
}
