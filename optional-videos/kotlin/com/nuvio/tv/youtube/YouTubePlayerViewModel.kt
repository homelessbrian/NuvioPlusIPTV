/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubePlayerViewModel.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import io.reactivex.Observable
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class YtVideoInfo(
    val videoId: String,
    val title: String,
    val author: String,
    val channelId: String?,
    /** The channel's profile picture. */
    val authorImage: String?,
    val subscribers: String?,
    val likeCount: String?,
    val dislikeCount: String?,
    /** "1.2M views", when YouTube provides it. */
    val viewCount: String?,
    /** The upload date as YouTube displays it. */
    val publishedDate: String?,
    val liked: Boolean,
    val disliked: Boolean,
    val subscribed: Boolean,
    val commentsKey: String?,
    val newestCommentsKey: String?,
    val liveChatKey: String?,
    /** The video's chapters, as (title, start in ms). */
    val chapters: List<Pair<String, Long>>,
    /** A live broadcast. */
    val isLive: Boolean = false,
    /** What the channel wrote under the video. */
    val description: String? = null
)

data class YtPlaylistRow(val id: String, val title: String, val contains: Boolean)

/**
 * The engine can return the same playlist twice: once from a local group (with a synthetic id)
 * and once from the account (with the real one). Titles are the reliable identity here.
 */
internal fun List<PlaylistInfo>.withoutDuplicatePlaylists(): List<PlaylistInfo> {
    val byTitle = LinkedHashMap<String, PlaylistInfo>()
    for (item in this) {
        val key = item.playlistId?.takeIf { it.isNotBlank() } ?: "title:" + item.title.orEmpty().trim().lowercase()
        val existing = byTitle[key]
        if (existing == null || (!existing.isSelected && item.isSelected)) {
            byTitle[key] = item
        }
    }
    return byTitle.values.toList()
}

data class YtComment(
    val author: String,
    val text: String,
    val likes: String?,
    val published: String?,
    /** What opens this comment's replies, if it has any. Also what liking the comment goes by. */
    val replyKey: String?,
    val replyCount: String?,
    /** You've liked this comment. */
    val liked: Boolean = false
) {
    /** This comment after its like is flipped, with the count moved by one when it's a plain number. */
    fun withLikeFlipped(): YtComment {
        val now = !liked
        val count = likes?.trim()?.toIntOrNull()?.let { (it + if (now) 1 else -1).coerceAtLeast(0).toString() }
            ?: if (now && likes.isNullOrBlank()) "1" else likes
        return copy(liked = now, likes = count)
    }
}

/**
 * Whether [id]'s details are asked for: a new video always; the one already here only when its details never arrived
 * (they failed, and nothing is on its way).
 */
internal fun shouldLoadDetails(current: String?, id: String, state: YtPlayerState): Boolean =
    current != id || (state.info == null && !state.loading)

data class YtChatLine(val id: String, val author: String, val message: String)

data class YtPlayerState(
    val info: YtVideoInfo? = null,
    val loading: Boolean = false,
    val signedIn: Boolean = false,
    /** A one-line result or problem to show in the panel. */
    val message: String? = null,
    val playlists: List<YtPlaylistRow>? = null,
    val comments: List<YtComment> = emptyList(),
    val commentsLoading: Boolean = false,
    val canLoadMoreComments: Boolean = false,
    /** 0 is Top comments, 1 is Newest first. */
    val commentsSort: Int = 0,
    val replies: List<YtComment> = emptyList(),
    val repliesLoading: Boolean = false,
    val canLoadMoreReplies: Boolean = false,
    /** YouTube's suggestions for the video on now, for the panel's Related list. */
    val related: List<YtItem> = emptyList(),
    val relatedLoading: Boolean = false
)

/**
 * What you can do about the YouTube video that's playing: like it, subscribe to its channel, save it to a
 * playlist, read its comments, follow its live chat. One per player screen; [load] picks up the video it's about.
 */
class YouTubePlayerViewModel(
    private val context: Context
) : ViewModel() {
    private companion object {
        const val TAG = "YouTubePlayerVM"
        const val CHAT_LINES = 40
    }

    private fun text(@StringRes id: Int, vararg args: Any): String =
        context.withAppLocale().getString(id, *args)

    private val _state = MutableStateFlow(YtPlayerState())
    val state: StateFlow<YtPlayerState> = _state.asStateFlow()

    private val _chat = MutableStateFlow<List<YtChatLine>>(emptyList())
    val chat: StateFlow<List<YtChatLine>> = _chat.asStateFlow()
    private var chatSubscription: Disposable? = null

    private val service: com.liskovsoft.mediaserviceinterfaces.ServiceManager
        get() = YouTubeAccountScopes.engine(context, videoScope)
    private val videoScope = YouTubeAccountScopes.current()
    private val media get() = service.mediaItemService

    private var videoId: String? = null
    private var nextCommentsKey: String? = null
    private var nextRepliesKey: String? = null
    private var commentsGen = 0
    private var repliesGen = 0

    fun load(id: String) {
        // The same video opened again keeps what it has. Details that never arrived are asked for again.
        if (!shouldLoadDetails(videoId, id, _state.value)) return
        videoId = id
        commentsGen++
        repliesGen++
        nextCommentsKey = null
        nextRepliesKey = null
        clearRelated()
        stopChat()
        _chat.value = emptyList()
        _state.value = YtPlayerState(loading = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val signed = service.signInService.isSigned
                    // The synchronous call returns null instead of going through the Rx wrapper,
                    // which turns a null into a "fromNullable result is null" error.
                    // Some clients answer with no details at all (live streams especially), so try
                    // the next client once rather than leaving the panel empty.
                    val first = runCatching { media.getMetadata(id) }.getOrNull()
                    val meta = first ?: run {
                        service.switchNextClientNow()
                        runCatching { media.getMetadata(id) }.getOrNull()
                    }
                    requireNotNull(meta) to signed
                }
            }
            result.fold(
                onSuccess = { (meta, signed) -> if (videoId == id) _state.update { it.copy(info = toInfo(id, meta), loading = false, signedIn = signed) } },
                onFailure = {
                    Log.e(TAG, "couldn't load details for $id", it)
                    if (videoId == id) _state.update { s -> s.copy(loading = false, message = text(R.string.nutube_details_failed)) }
                }
            )
        }
    }

    private fun toInfo(id: String, m: MediaItemMetadata) = YtVideoInfo(
        videoId = id,
        title = m.title.orEmpty(),
        author = m.author.orEmpty(),
        channelId = m.channelId,
        authorImage = m.authorImageUrl?.takeIf { it.isNotBlank() },
        subscribers = m.subscriberCount,
        likeCount = m.likeCount,
        dislikeCount = m.dislikeCount?.takeIf { it.isNotBlank() },
        viewCount = m.viewCount?.takeIf { it.isNotBlank() },
        publishedDate = m.publishedDate?.takeIf { it.isNotBlank() },
        liked = m.likeStatus == MediaItemMetadata.LIKE_STATUS_LIKE,
        disliked = m.likeStatus == MediaItemMetadata.LIKE_STATUS_DISLIKE,
        subscribed = m.isSubscribed,
        commentsKey = m.commentsKey,
        newestCommentsKey = m.newestCommentsKey,
        liveChatKey = m.liveChatKey?.takeIf { it.isNotBlank() },
        chapters = m.chapters.orEmpty().mapNotNull { c -> c.title?.takeIf { it.isNotBlank() }?.let { it to c.startTimeMs } },
        isLive = m.isLive,
        description = m.description?.trim()?.takeIf { it.isNotEmpty() }
    )

    private fun item(info: YtVideoInfo) = YouTubeMediaItem.fromIds(info.videoId, info.channelId)

    /** Runs a change on YouTube, then [apply]s its effect to what's shown. Signed-out users are told why not. */
    private fun act(kind: String, okMessage: String, call: (YtVideoInfo) -> Observable<Void>, apply: (YtVideoInfo) -> YtVideoInfo) {
        val info = _state.value.info ?: return
        if (!_state.value.signedIn) {
            _state.update { it.copy(message = text(R.string.nutube_sign_in_first)) }
            return
        }
        // A second press before YouTube answered would send the same change again and count it twice.
        if (!underWay.add(kind)) return
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { runCatching { call(info).ignoreElements().blockingAwait() } }
                if (videoId != info.videoId) return@launch
                result.fold(
                    onSuccess = { _state.update { s -> s.copy(info = s.info?.let(apply), message = okMessage) } },
                    onFailure = {
                        Log.e(TAG, "action failed", it)
                        _state.update { s -> s.copy(message = text(R.string.nutube_try_again)) }
                    }
                )
            } finally {
                underWay.remove(kind)
            }
        }
    }

    /** What is being changed on YouTube right now: "rate" (like and dislike), "subscribe", a playlist's id. Main thread only. */
    private val underWay = HashSet<String>()

    /**
     * The like count moved by [by] when YouTube wrote it as a plain number. Short forms such as
     * "1.2K" can't be moved reliably, so those are left as they are.
     */
    private fun YtVideoInfo.moveLikeCount(by: Int): YtVideoInfo {
        if (by == 0) return this
        val plain = likeCount?.trim()
            ?.replace(",", "")?.replace(".", "")?.replace(" ", "")?.replace("\u00A0", "")
            ?: return this
        val count = plain.toIntOrNull() ?: return this
        return copy(likeCount = (count + by).coerceAtLeast(0).toString())
    }

    fun toggleLike() {
        val liked = _state.value.info?.liked == true
        act("rate", if (liked) text(R.string.nutube_like_removed) else text(R.string.nutube_liked),
            { if (liked) media.removeLikeObserve(item(it)) else media.setLikeObserve(item(it)) },
            { it.copy(liked = !liked, disliked = false).moveLikeCount(if (liked) -1 else 1) })
    }

    fun toggleDislike() {
        val disliked = _state.value.info?.disliked == true
        act("rate", if (disliked) text(R.string.nutube_dislike_removed) else text(R.string.nutube_disliked),
            { if (disliked) media.removeDislikeObserve(item(it)) else media.setDislikeObserve(item(it)) },
            {
                // Disliking a video you liked takes that like away.
                val removedLike = !disliked && it.liked
                it.copy(disliked = !disliked, liked = false).moveLikeCount(if (removedLike) -1 else 0)
            })
    }

    fun toggleSubscribe() {
        val subscribed = _state.value.info?.subscribed == true
        val channel = _state.value.info?.channelId
        if (channel == null) {
            _state.update { it.copy(message = text(R.string.nutube_no_channel_sub)) }
            return
        }
        act("subscribe", if (subscribed) text(R.string.nutube_unsubscribed) else text(R.string.nutube_subscribed),
            { if (subscribed) media.unsubscribeObserve(channel) else media.subscribeObserve(channel) },
            { it.copy(subscribed = !subscribed) })
    }

    /** A one-line answer under the list. */
    fun say(message: String) = _state.update { it.copy(message = message) }

    /** Keeps this video's channel off the YouTube page, until you bring it back in Settings. */
    fun hideChannel() {
        val info = _state.value.info ?: return
        val id = info.channelId
        if (id == null) {
            _state.update { it.copy(message = text(R.string.nutube_no_channel_hide)) }
            return
        }
        YouTubeSettings.hideChannel(context, id, info.author.ifBlank { text(R.string.nutube_this_channel) })
        _state.update { it.copy(message = text(R.string.nutube_hidden, info.author)) }
    }

    // ---- playlists ----

    fun loadPlaylists() {
        val info = _state.value.info ?: return
        if (!_state.value.signedIn) {
            _state.update { it.copy(message = text(R.string.nutube_sign_in_first)) }
            return
        }
        _state.update { it.copy(playlists = null, loading = true, message = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { media.getPlaylistsInfoObserve(info.videoId).blockingFirst() } }
            if (videoId != info.videoId) return@launch
            _state.update { s ->
                s.copy(
                    loading = false,
                    playlists = result.getOrNull().orEmpty()
                        .withoutDuplicatePlaylists()
                        .map { YtPlaylistRow(it.playlistId.orEmpty(), it.title.orEmpty(), it.isSelected) },
                    message = if (result.isFailure) text(R.string.nutube_playlists_failed) else null
                )
            }
        }
    }

    fun togglePlaylist(row: YtPlaylistRow) {
        val info = _state.value.info ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val call = if (row.contains) media.removeFromPlaylistObserve(row.id, info.videoId)
                    else media.addToPlaylistObserve(row.id, info.videoId)
                    call.ignoreElements().blockingAwait()
                }
            }
            if (videoId != info.videoId) return@launch
            _state.update { s ->
                if (result.isSuccess) {
                    s.copy(
                        playlists = s.playlists?.map { if (it.id == row.id) it.copy(contains = !row.contains) else it },
                        message = if (row.contains) text(R.string.nutube_removed_from, row.title) else text(R.string.nutube_saved_to, row.title)
                    )
                } else s.copy(message = text(R.string.nutube_try_again))
            }
        }
    }

    // ---- comments ----

    private fun toComment(c: CommentItem) = YtComment(
        author = c.authorName.orEmpty(),
        text = c.message.orEmpty(),
        likes = c.likeCount,
        published = c.publishedDate,
        replyKey = c.nestedCommentsKey?.takeIf { it.isNotBlank() },
        replyCount = c.replyCount?.takeIf { it.isNotBlank() },
        liked = c.isLiked
    )

    /** Loads the comments in the chosen order. Does nothing if that order is already showing. */
    fun loadComments(newest: Boolean = _state.value.commentsSort == 1) {
        val info = _state.value.info ?: return
        val sort = if (newest) 1 else 0
        if (_state.value.commentsSort == sort && _state.value.comments.isNotEmpty()) return
        val key = if (newest) info.newestCommentsKey else info.commentsKey
        if (key.isNullOrBlank()) {
            _state.update {
                it.copy(message = if (newest) text(R.string.nutube_comments_newest_off) else text(R.string.nutube_comments_off))
            }
            return
        }
        nextCommentsKey = null
        val gen = ++commentsGen
        _state.update { it.copy(comments = emptyList(), commentsSort = sort, canLoadMoreComments = false, message = null) }
        fetchComments(key, gen)
    }

    /**
     * Likes a comment, or takes the like back, from holding OK on it. YouTube is asked first; the row shows the
     * change once that went through. Signed-out viewers are told how to sign in.
     */
    fun toggleCommentLike(comment: YtComment) {
        if (!_state.value.signedIn) {
            _state.update { it.copy(message = text(R.string.nutube_sign_in_first)) }
            return
        }
        val key = comment.replyKey
        if (key == null) {
            _state.update { it.copy(message = text(R.string.nutube_comment_like_failed)) }
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { service.commentsService.toggleLikeObserve(key).ignoreElements().blockingAwait() }
            }
            result.fold(
                onSuccess = {
                    _state.update { s ->
                        s.copy(
                            comments = s.comments.map { if (it.replyKey == key) it.withLikeFlipped() else it },
                            message = if (comment.liked) text(R.string.nutube_like_removed) else text(R.string.nutube_liked)
                        )
                    }
                },
                onFailure = {
                    Log.e(TAG, "comment like failed", it)
                    _state.update { s -> s.copy(message = text(R.string.nutube_try_again)) }
                }
            )
        }
    }

    fun loadMoreComments() {
        val key = nextCommentsKey ?: return
        if (_state.value.commentsLoading) return
        fetchComments(key, commentsGen)
    }

    private fun fetchComments(key: String, gen: Int) {
        _state.update { it.copy(commentsLoading = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { service.commentsService.getCommentsObserve(key).blockingFirst() } }
            // An answer for an order you've since left isn't wanted.
            if (gen != commentsGen) return@launch
            val group = result.getOrNull()
            // A page that failed can be asked for again.
            nextCommentsKey = if (result.isFailure) key else group?.nextCommentsKey
            _state.update { s ->
                s.copy(
                    commentsLoading = false,
                    comments = s.comments + group?.comments.orEmpty().filter { !it.isEmpty }.map(::toComment),
                    canLoadMoreComments = nextCommentsKey != null,
                    message = if (result.isFailure) text(R.string.nutube_comments_failed) else null
                )
            }
        }
    }

    // ---- related ----

    private var relatedGen = 0
    /** YouTube answered for this video, with or without suggestions: not asked again each time the bar comes up. */
    private var relatedAnswered = false

    /** Loads YouTube's suggestions for the video on now. */
    fun loadRelated() {
        val id = videoId ?: return
        if (_state.value.related.isNotEmpty() || relatedAnswered || _state.value.relatedLoading) return
        val gen = ++relatedGen
        _state.update { it.copy(relatedLoading = true, message = null) }
        val hidden = YouTubeSettings.hiddenVideos(context).toSet()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    media.getMetadata(id)?.suggestions.orEmpty()
                        .flatMap { it.mediaItems.orEmpty() }
                        .mapNotNull { it.toRelated() }
                        .filter { it.videoId != id }
                        .filter { it.kind != YtKind.VIDEO || it.videoId !in hidden }
                }
            }
            if (gen != relatedGen) return@launch
            relatedAnswered = result.isSuccess
            _state.update { s ->
                s.copy(
                    relatedLoading = false,
                    related = result.getOrNull().orEmpty().distinctBy { item ->
                        when (item.kind) {
                            YtKind.CHANNEL -> "c:" + (item.channelId ?: item.title)
                            else -> "v:" + (item.videoId ?: item.title)
                        }
                    },
                    message = if (result.isFailure) text(R.string.nutube_related_failed) else null
                )
            }
        }
    }

    fun clearRelated() {
        relatedGen++
        relatedAnswered = false
        _state.update { it.copy(related = emptyList(), relatedLoading = false) }
    }

    private fun MediaItem.toRelated(): YtItem? {
        if (type == MediaItem.TYPE_CHANNEL) {
            val id = channelId ?: reloadPageKey ?: return null
            return YtItem(
                kind = YtKind.CHANNEL,
                videoId = null,
                title = title.orEmpty(),
                author = author,
                meta = secondTitle?.toString()?.takeIf { it.isNotBlank() },
                thumbnail = cardImageUrl,
                badge = badgeText,
                isLive = false,
                channelId = id,
                percentWatched = 0,
                source = this
            )
        }
        if (type == MediaItem.TYPE_PLAYLIST) return null
        val id = videoId ?: return null
        if (isLive) return null
        return YtItem(
            kind = YtKind.VIDEO,
            videoId = id,
            title = title.orEmpty(),
            author = author,
            thumbnail = cardImageUrl,
            badge = badgeText,
            isLive = isLive,
            isShorts = isShorts,
            channelId = channelId,
            percentWatched = percentWatched.coerceIn(0, 100),
            source = this
        )
    }

    // ---- replies ----

    fun loadReplies(key: String) {
        nextRepliesKey = null
        val gen = ++repliesGen
        _state.update { it.copy(replies = emptyList(), canLoadMoreReplies = false, message = null) }
        fetchReplies(key, gen)
    }

    fun loadMoreReplies() {
        val key = nextRepliesKey ?: return
        if (_state.value.repliesLoading) return
        fetchReplies(key, repliesGen)
    }

    fun clearReplies() {
        repliesGen++
        nextRepliesKey = null
        _state.update { it.copy(replies = emptyList(), repliesLoading = false, canLoadMoreReplies = false) }
    }

    private fun fetchReplies(key: String, gen: Int) {
        _state.update { it.copy(repliesLoading = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { service.commentsService.getCommentsObserve(key).blockingFirst() } }
            if (gen != repliesGen) return@launch
            val group = result.getOrNull()
            // A page that failed can be asked for again.
            nextRepliesKey = if (result.isFailure) key else group?.nextCommentsKey
            _state.update { s ->
                s.copy(
                    repliesLoading = false,
                    replies = s.replies + group?.comments.orEmpty().filter { !it.isEmpty }.map(::toComment),
                    canLoadMoreReplies = nextRepliesKey != null,
                    message = if (result.isFailure) text(R.string.nutube_replies_failed) else null
                )
            }
        }
    }

    // ---- live chat ----

    /** Starts following the live chat of a live stream. Messages arrive in [chat], newest last. */
    fun startChat() {
        val key = _state.value.info?.liveChatKey ?: return
        if (chatSubscription?.isDisposed == false) return
        chatSubscription = service.liveChatService.openLiveChatObserve(key)
            .subscribeOn(Schedulers.io())
            .subscribe(
                { item ->
                    val line = YtChatLine(item.id.orEmpty(), item.authorName.orEmpty(), item.message.orEmpty())
                    if (line.message.isNotBlank()) {
                        _chat.update { (it + line).takeLast(CHAT_LINES) }
                    }
                },
                { Log.w(TAG, "live chat ended", it) }
            )
    }

    fun stopChat() {
        chatSubscription?.dispose()
        chatSubscription = null
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        stopChat()
    }
}
