/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDetailsLoadTest {
    private val info = YtVideoInfo(
        videoId = "a", title = "A", author = "B", channelId = null, authorImage = null, subscribers = null,
        likeCount = null, dislikeCount = null, viewCount = null, publishedDate = null, liked = false, disliked = false,
        subscribed = false, commentsKey = null, newestCommentsKey = null, liveChatKey = null, chapters = emptyList(),
    )

    @Test fun anotherVideoIsAlwaysLoaded() {
        assertTrue(shouldLoadDetails(null, "a", YtPlayerState()))
        assertTrue(shouldLoadDetails("b", "a", YtPlayerState(info = info.copy(videoId = "b"))))
    }

    @Test fun theSameVideoKeepsItsDetails() {
        assertFalse(shouldLoadDetails("a", "a", YtPlayerState(info = info)))
    }

    @Test fun theSameVideoIsNotAskedForTwiceAtOnce() {
        assertFalse(shouldLoadDetails("a", "a", YtPlayerState(loading = true)))
    }

    @Test fun detailsThatFailedAreAskedForAgain() {
        assertTrue(shouldLoadDetails("a", "a", YtPlayerState(loading = false, message = "Couldn't load the details")))
    }
}
