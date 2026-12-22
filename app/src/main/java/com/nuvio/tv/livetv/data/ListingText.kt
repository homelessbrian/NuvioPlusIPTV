package com.nuvio.tv.livetv.data

import android.database.CharArrayBuffer
import android.database.Cursor

/**
 * The text of the show a whole-guide read is on. The same few arrays are used for every show, so one nobody
 * wants never becomes strings. Only good until the read moves to the next show.
 */
class ListingText internal constructor() {
    val titleChars = CharArrayBuffer(TITLE)
    val descriptionChars = CharArrayBuffer(DESCRIPTION)
    val categoryChars = CharArrayBuffer(CATEGORY)
    var hasDescription = false
        private set
    var hasCategory = false
        private set

    fun title() = String(titleChars.data, 0, titleChars.sizeCopied)
    fun description() = if (hasDescription) String(descriptionChars.data, 0, descriptionChars.sizeCopied) else null
    fun category() = if (hasCategory) String(categoryChars.data, 0, categoryChars.sizeCopied) else null

    /** Title, description and category, in three columns from [column]. */
    internal fun read(row: Cursor, column: Int) {
        copy(row, column, titleChars, TITLE)
        hasDescription = copy(row, column + 1, descriptionChars, DESCRIPTION)
        hasCategory = copy(row, column + 2, categoryChars, CATEGORY)
    }

    private fun copy(row: Cursor, column: Int, into: CharArrayBuffer, usual: Int): Boolean {
        // Android makes a longer array for a longer text, and copies the whole array back and forth for every
        // text after it: one very long description must not slow down all the rest.
        if (into.data.size > usual) into.data = CharArray(usual)
        into.sizeCopied = 0
        if (row.isNull(column)) return false
        row.copyStringToBuffer(column, into)
        return true
    }

    private companion object {
        const val TITLE = 256
        const val DESCRIPTION = 1_024
        const val CATEGORY = 128
    }
}
