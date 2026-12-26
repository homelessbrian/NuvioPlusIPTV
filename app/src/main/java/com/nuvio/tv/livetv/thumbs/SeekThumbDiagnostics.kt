package com.nuvio.tv.livetv.thumbs

/** How bright a picture is, 0 (black) to 255 (white): tells a blank thumbnail from a real one. */
internal data class PictureLook(val average: Int, val darkest: Int, val brightest: Int) {
    val blank: Boolean get() = brightest - darkest < FLAT_SPREAD || average < DARK_AVERAGE

    override fun toString() = "brightness $average ($darkest to $brightest)" + if (blank) ", looks blank" else ""

    companion object {
        private const val FLAT_SPREAD = 12
        private const val DARK_AVERAGE = 12

        /** [pixels] are ARGB, as Bitmap.getPixels gives them. */
        fun of(pixels: IntArray): PictureLook {
            if (pixels.isEmpty()) return PictureLook(0, 0, 0)
            var sum = 0L
            var low = 255
            var high = 0
            for (p in pixels) {
                val luma = (((p shr 16) and 0xff) * 299 + ((p shr 8) and 0xff) * 587 + (p and 0xff) * 114) / 1000
                sum += luma
                if (luma < low) low = luma
                if (luma > high) high = luma
            }
            return PictureLook((sum / pixels.size).toInt(), low, high)
        }
    }
}

/**
 * What happened to one video's thumbnails, for the Live TV report: the first few pictures and the
 * first few problems in full, then running totals. The report is short, so lines are limited.
 * Never give it a link: links can carry the account's password.
 */
internal class SeekThumbDiagnostics(
    /** The totals after each picture or problem: kept where later report lines can't push them out. */
    private val keep: (String) -> Unit = {},
    private val log: (String) -> Unit,
) {
    private var pictures = 0
    private var blank = 0
    private var dropped = 0
    private var missing = 0
    private var samples = 0
    private var problems = 0
    private var reported = 0

    /** A picture that will be shown: just made, or read back from the saved folder. */
    @Synchronized
    fun picture(at: String, from: String, look: PictureLook) {
        pictures++
        if (look.blank) blank++
        val full = if (look.blank) problems++ < MAX_PROBLEMS else samples++ < MAX_SAMPLES
        if (full) log("Seek thumbnails: picture at $at from $from: $look")
        keep(counts())
        totalsWhenDue()
    }

    /** A black picture that was thrown away. */
    @Synchronized
    fun dropped(at: String, from: String) {
        dropped++
        if (problems++ < MAX_PROBLEMS) log("Seek thumbnails: picture at $at from $from was black, thrown away")
        keep(counts())
        totalsWhenDue()
    }

    /** No picture came at all. */
    @Synchronized
    fun missing(at: String, why: String) {
        missing++
        if (problems++ < MAX_PROBLEMS) log("Seek thumbnails: no picture at $at: $why")
        keep(counts())
        totalsWhenDue()
    }

    /** The totals so far, if anything happened since they were last written. */
    @Synchronized
    fun totals() {
        val tried = pictures + dropped + missing
        if (tried == reported) return
        reported = tried
        log("Seek thumbnails: so far ${counts()}")
    }

    private fun counts() = "$pictures shown ($blank look blank), $dropped black thrown away, $missing missing"

    private fun totalsWhenDue() {
        if (pictures + dropped + missing - reported >= TOTALS_EVERY) totals()
    }

    private companion object {
        const val MAX_SAMPLES = 3
        const val MAX_PROBLEMS = 8
        const val TOTALS_EVERY = 20
    }
}
