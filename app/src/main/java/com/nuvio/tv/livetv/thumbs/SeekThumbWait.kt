package com.nuvio.tv.livetv.thumbs

/**
 * What the preview says while a video has no picture yet. A slow first read says so and is noted
 * once; reading goes on, and the first picture puts things back.
 */
internal class SeekThumbWait {
    @Volatile
    var message: String = SeekThumbs.MSG_MAKING
        private set

    /** The first picture is taking too long. True the first time, so the report gets one line. */
    @Synchronized
    fun slow(): Boolean {
        // Black pictures have already ended the message: that isn't slowness.
        if (message != SeekThumbs.MSG_MAKING) return false
        message = SeekThumbs.MSG_SLOW
        return true
    }

    /** No picture and none in sight: just the time. */
    @Synchronized
    fun nothingInSight() {
        message = SeekThumbs.MSG_NONE
    }

    @Synchronized
    fun picture() {
        message = SeekThumbs.MSG_MAKING
    }
}
