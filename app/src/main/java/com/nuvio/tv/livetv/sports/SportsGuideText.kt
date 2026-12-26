package com.nuvio.tv.livetv.sports

/**
 * Picks the guide shows that have one of [terms] in their text, a bounded batch at a time, in the order they were
 * added. Shows without one are dropped by the native scan before anything is made of them.
 */
internal class SportsGuideText(
    terms: Collection<String>,
    private val wantDescription: Boolean,
    private val checkpoint: () -> Unit,
    private val onRow: (List<String>, Long, Long, String, String?, String?, String, String) -> Unit,
    nativeEnabled: Boolean = true,
    open: (Array<String>) -> SportsTextNative.Kernel? = SportsTextNative::open,
) : AutoCloseable {
    private var rows = 0
    private var used = 0
    private var asideUsed = 0
    private var failed = false
    private var closed = false
    // Open last: no later field allocation may strand a native dictionary if construction fails.
    private val batch = if (nativeEnabled) createBatch(terms, open) else null

    /** A show's text as the first characters of each array; a length of -1 is a text the show doesn't have. */
    fun add(
        channels: List<String>, start: Long, stop: Long,
        title: CharArray, titleLength: Int,
        description: CharArray, descriptionLength: Int,
        category: CharArray, categoryLength: Int,
    ) {
        check(!closed) { "Sports text scan is closed" }
        val descriptionChars = maxOf(descriptionLength, 0)
        val categoryChars = maxOf(categoryLength, 0)
        // Everything counts, also what isn't looked through: a batch must not hold on to
        // hundreds of very large descriptions or categories.
        val chars = titleLength.toLong() + descriptionChars + categoryChars
        val looked = titleLength + if (wantDescription) descriptionChars else 0
        val aside = (chars - looked).toInt()
        val oversized = chars > MAX_ROW_CHARS
        if (batch != null && !failed && (oversized || rows == MAX_ROWS || used + looked > MAX_CHARS || asideUsed + aside > MAX_ASIDE)) flush()
        if (batch == null || failed || oversized) {
            if (batch != null && oversized) checkpoint()
            emitManaged(channels, start, stop, String(title, 0, titleLength),
                if (descriptionLength < 0) null else String(description, 0, descriptionLength),
                if (categoryLength < 0) null else String(category, 0, categoryLength))
            return
        }
        val row = rows++
        batch.channels[row] = channels
        batch.starts[row] = start
        batch.stops[row] = stop
        batch.offsets[row] = used
        batch.titleLengths[row] = titleLength
        batch.descriptionLengths[row] = if (wantDescription) descriptionChars else 0
        batch.descriptionSizes[row] = descriptionLength
        batch.asideOffsets[row] = asideUsed
        batch.categorySizes[row] = categoryLength
        System.arraycopy(title, 0, batch.packed, used, titleLength)
        used += titleLength
        if (wantDescription) {
            System.arraycopy(description, 0, batch.packed, used, descriptionChars)
            used += descriptionChars
        } else {
            System.arraycopy(description, 0, batch.aside, asideUsed, descriptionChars)
            asideUsed += descriptionChars
        }
        System.arraycopy(category, 0, batch.aside, asideUsed, categoryChars)
        asideUsed += categoryChars
    }

    fun finish() { check(!closed) { "Sports text scan is closed" }; flush() }

    private fun flush() {
        if (rows == 0) return
        val batch = checkNotNull(batch)
        checkpoint()
        // No callbacks run inside this catch. Cancellation or a callback failure must never
        // replay a successful prefix, and only a complete valid native reply may be emitted.
        val result = if (failed) null else try {
            batch.kernel.filter(batch.packed, used, batch.offsets, batch.titleLengths, batch.descriptionLengths, rows)
                ?.takeIf(::valid)
        } catch (cancelled: java.util.concurrent.CancellationException) { throw cancelled }
          catch (_: RuntimeException) { null }
          catch (_: LinkageError) { null }
          catch (_: OutOfMemoryError) { null }
        if (result == null) {
            failed = true
            for (row in 0 until rows) emitManaged(batch, row)
        } else result.rows.forEachIndexed { i, row ->
            val title = result.titles[i]
            // (A show with a character only the full clean-up can judge comes back without its text.)
            if (title == null) emitManaged(batch, row)
            else onRow(batch.channels[row]!!, batch.starts[row], batch.stops[row], batch.title(row), description(batch, row), batch.category(row),
                title, if (batch.descriptionLengths[row] == 0) "" else result.descriptions[i]!!)
        }
        rows = 0
        used = 0
        asideUsed = 0
        checkpoint()
    }

    private fun valid(result: SportsTextNative.Batch): Boolean {
        val batch = checkNotNull(batch)
        if (result.rows.size != result.titles.size || result.rows.size != result.descriptions.size) return false
        var previous = -1
        result.rows.forEachIndexed { i, row ->
            if (row <= previous || row >= rows) return false
            val title = result.titles[i]
            val description = result.descriptions[i]
            if ((title == null) != (description == null) ||
                (title?.length ?: 0) > batch.titleLengths[row] * 4 + 2 ||
                (description?.length ?: 0) > batch.descriptionLengths[row] * 4 + 2) return false
            previous = row
        }
        return true
    }

    private fun description(batch: Batch, row: Int): String? = batch.descriptionSizes[row].let { size ->
        when {
            size < 0 -> null
            wantDescription -> String(batch.packed, batch.offsets[row] + batch.titleLengths[row], size)
            else -> String(batch.aside, batch.asideOffsets[row], size)
        }
    }

    private fun Batch.title(row: Int) = String(packed, offsets[row], titleLengths[row])

    private fun Batch.category(row: Int): String? = categorySizes[row].let { size ->
        val before = if (wantDescription) 0 else maxOf(descriptionSizes[row], 0)
        if (size < 0) null else String(aside, asideOffsets[row] + before, size)
    }

    private fun emitManaged(batch: Batch, row: Int) =
        emitManaged(batch.channels[row]!!, batch.starts[row], batch.stops[row], batch.title(row), description(batch, row), batch.category(row))

    private fun emitManaged(channels: List<String>, start: Long, stop: Long, title: String, description: String?, category: String?) =
        onRow(channels, start, stop, title, description, category, SportsCatalog.norm(title),
            if (wantDescription && !description.isNullOrEmpty()) SportsCatalog.norm(description) else "")

    override fun close() {
        if (closed) return
        closed = true
        // An interrupted scan discards its pending rows, rather than publishing them on close.
        rows = 0
        batch?.kernel?.close()
    }

    /** The shows waiting for the native scan: what it looks through in [packed], the rest of their text in [aside]. */
    private class Batch(val kernel: SportsTextNative.Kernel) {
        val packed = CharArray(MAX_CHARS)
        val aside = CharArray(MAX_ASIDE)
        val channels = arrayOfNulls<List<String>>(MAX_ROWS)
        val starts = LongArray(MAX_ROWS)
        val stops = LongArray(MAX_ROWS)
        val offsets = IntArray(MAX_ROWS)
        val titleLengths = IntArray(MAX_ROWS)
        val descriptionLengths = IntArray(MAX_ROWS)
        val descriptionSizes = IntArray(MAX_ROWS)
        val asideOffsets = IntArray(MAX_ROWS)
        val categorySizes = IntArray(MAX_ROWS)
    }

    private companion object {
        const val MAX_ROWS = 256
        const val MAX_CHARS = 65_536
        const val MAX_ASIDE = 32_768
        const val MAX_ROW_CHARS = 8_192
        const val MAX_TERMS = 16_384

        fun createBatch(terms: Collection<String>, open: (Array<String>) -> SportsTextNative.Kernel?): Batch? {
            var kernel: SportsTextNative.Kernel? = null
            try {
                val words = dictionary(terms) ?: return null
                kernel = open(words) ?: return null
                return Batch(kernel)
            } catch (cancelled: java.util.concurrent.CancellationException) {
                kernel?.close()
                throw cancelled
            } catch (_: RuntimeException) { kernel?.close(); return null }
              catch (_: LinkageError) { kernel?.close(); return null }
              catch (_: OutOfMemoryError) { kernel?.close(); return null }
        }

        fun dictionary(terms: Collection<String>): Array<String>? {
            if (terms.isEmpty() || terms.size > MAX_TERMS) return null
            var characters = 0L
            for (word in terms) {
                characters += word.length
                if (characters > 262_144) return null
            }
            // Unsupported terms delegate the complete operation, rather than narrowing its
            // query. Existing managed matching handles every Unicode/spacing case unchanged.
            if (terms.any { !cleanedUp(it) }) return null
            val words = terms.toHashSet()
            // Arabic "to the" swallows a name's own "al": look for the rest of the name too.
            for (term in terms) if (term.length > 3 && term.startsWith("ال")) words += term.substring(2)
            return words.takeIf { it.size <= MAX_TERMS }?.toTypedArray()
        }

        /** As SportsCatalog.norm writes a term: no spare spaces, and only characters it leaves in. */
        fun cleanedUp(term: String): Boolean {
            if (term.isEmpty() || term.first() == ' ' || term.last() == ' ' || "  " in term) return false
            return term.indices.all { i ->
                val c = term[i]
                c in 'a'..'z' || c in '0'..'9' || c == ' ' || SportsScripts.isForeign(c) && SportsScripts.fold(c) == c &&
                    (!SportsScripts.isAlone(c) || (i == 0 || term[i - 1] == ' ') && (i == term.lastIndex || term[i + 1] == ' '))
            }
        }
    }
}
