package com.nuvio.tv.data.repository

import com.nuvio.tv.core.tracking.CustomTrackingKeys
import com.nuvio.tv.data.remote.api.TraktApi
import com.nuvio.tv.data.remote.dto.trakt.TraktCommentDto
import com.nuvio.tv.data.remote.dto.trakt.TraktIdsDto
import com.nuvio.tv.data.remote.dto.trakt.TraktSearchResultDto
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.TraktCommentReview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

private const val COMMENTS_SORT = "likes"
private const val COMMENTS_LIMIT = 100
private const val COMMENTS_CACHE_TTL_MS = 10 * 60_000L
private val INLINE_SPOILER_REGEX = Regex(
    "\\[spoiler\\].*?\\[/spoiler\\]",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val INLINE_SPOILER_TAG_REGEX = Regex("\\[/?spoiler\\]", RegexOption.IGNORE_CASE)

internal enum class TraktCommentsType(val apiValue: String) {
    MOVIE("movie"),
    SHOW("show"),
    EPISODE("show")
}

internal data class ResolvedCommentsTarget(
    val type: TraktCommentsType,
    val pathId: String,
    val season: Int? = null,
    val episode: Int? = null
)

data class TraktCommentsPage(
    val items: List<TraktCommentReview>,
    val currentPage: Int,
    val pageCount: Int,
    val itemCount: Int
)

@Singleton
class TraktCommentsService @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val traktApi: TraktApi,
    private val traktAuthService: TraktAuthService,
    private val tmdbReviewsService: TmdbReviewsService
) {
    private data class TimedCache(
        val pages: Map<Int, List<TraktCommentReview>>,
        val pageCount: Int,
        val itemCount: Int,
        val updatedAtMs: Long
    )

    private val cacheMutex = Mutex()
    private val cache = mutableMapOf<String, TimedCache>()

    suspend fun getCommentsPage(
        meta: Meta,
        fallbackItemId: String? = null,
        fallbackItemType: String? = null,
        targetEpisode: com.nuvio.tv.domain.model.Video? = null,
        page: Int = 1,
        forceRefresh: Boolean = false
    ): TraktCommentsPage = coroutineScope {
        CustomTrackingKeys.init(appContext)
        val tmdbDeferred: kotlinx.coroutines.Deferred<List<TraktCommentReview>>? =
            if (page == 1 && targetEpisode == null && CustomTrackingKeys.tmdbReviewsEnabled.value) {
                async { runCatching { tmdbReviewsService.getReviews(meta) }.getOrDefault(emptyList()) }
            } else {
                null
            }
        val traktPageResult = runCatching {
            getTraktCommentsPageInternal(meta, fallbackItemId, fallbackItemType, targetEpisode, page, forceRefresh)
        }
        val tmdbReviews = tmdbDeferred?.await().orEmpty()
        val traktPage = traktPageResult.getOrNull()
        if (traktPage == null) {
            if (tmdbReviews.isNotEmpty()) {
                return@coroutineScope TraktCommentsPage(
                    items = tmdbReviews,
                    currentPage = 1,
                    pageCount = 1,
                    itemCount = tmdbReviews.size
                )
            }
            throw traktPageResult.exceptionOrNull()
                ?: IllegalStateException(appContext.getString(com.nuvio.tv.R.string.trakt_comments_error_request_failed))
        }
        if (tmdbReviews.isEmpty()) return@coroutineScope traktPage
        val merged = interleaveComments(traktPage.items, tmdbReviews)
        TraktCommentsPage(
            items = merged,
            currentPage = traktPage.currentPage,
            pageCount = traktPage.pageCount,
            itemCount = traktPage.itemCount + tmdbReviews.size
        )
    }

    private fun interleaveComments(
        traktItems: List<TraktCommentReview>,
        tmdbItems: List<TraktCommentReview>
    ): List<TraktCommentReview> {
        if (traktItems.isEmpty()) return tmdbItems
        if (tmdbItems.isEmpty()) return traktItems
        val out = ArrayList<TraktCommentReview>(traktItems.size + tmdbItems.size)
        var ti = 0
        var mi = 0
        while (ti < traktItems.size || mi < tmdbItems.size) {
            repeat(2) {
                if (ti < traktItems.size) out.add(traktItems[ti++])
            }
            if (mi < tmdbItems.size) out.add(tmdbItems[mi++])
        }
        return out
    }

    private suspend fun getTraktCommentsPageInternal(
        meta: Meta,
        fallbackItemId: String? = null,
        fallbackItemType: String? = null,
        targetEpisode: com.nuvio.tv.domain.model.Video? = null,
        page: Int = 1,
        forceRefresh: Boolean = false
    ): TraktCommentsPage {
        val target = resolveCommentsTarget(meta, fallbackItemId, fallbackItemType, targetEpisode)
            ?: return TraktCommentsPage(
                items = emptyList(),
                currentPage = page,
                pageCount = 0,
                itemCount = 0
            )
        val cacheKey = buildString {
            append(target.type.apiValue)
            append('|')
            append(target.pathId)
            if (target.type == TraktCommentsType.EPISODE) {
                append('|')
                append(target.season ?: -1)
                append('|')
                append(target.episode ?: -1)
            }
        }

        if (forceRefresh) {
            cacheMutex.withLock {
                cache.remove(cacheKey)
            }
        }

        if (!forceRefresh) {
            cacheMutex.withLock {
                val cached = cache[cacheKey]
                if (
                    cached != null &&
                    System.currentTimeMillis() - cached.updatedAtMs <= COMMENTS_CACHE_TTL_MS &&
                    cached.pages.containsKey(page)
                ) {
                    return TraktCommentsPage(
                        items = cached.pages.getValue(page),
                        currentPage = page,
                        pageCount = cached.pageCount,
                        itemCount = cached.itemCount
                    )
                }
            }
        }

        val response = executeCommentsRequest { authHeader ->
            when (target.type) {
                TraktCommentsType.MOVIE -> traktApi.getMovieComments(
                    authorization = authHeader,
                    id = target.pathId,
                    sort = COMMENTS_SORT,
                    page = page,
                    limit = COMMENTS_LIMIT
                )

                TraktCommentsType.SHOW -> traktApi.getShowComments(
                    authorization = authHeader,
                    id = target.pathId,
                    sort = COMMENTS_SORT,
                    page = page,
                    limit = COMMENTS_LIMIT
                )

                TraktCommentsType.EPISODE -> traktApi.getEpisodeComments(
                    authorization = authHeader,
                    id = target.pathId,
                    season = target.season
                        ?: throw IllegalStateException("Missing episode season for Trakt comments"),
                    episode = target.episode
                        ?: throw IllegalStateException("Missing episode number for Trakt comments"),
                    sort = COMMENTS_SORT,
                    page = page,
                    limit = COMMENTS_LIMIT
                )
            }
        } ?: throw IllegalStateException(appContext.getString(com.nuvio.tv.R.string.trakt_comments_error_request_failed))

        val comments = when {
            response.code() == 404 -> emptyList()
            !response.isSuccessful -> throw IllegalStateException("Failed to load Trakt reviews (${response.code()})")
            else -> response.body().orEmpty()
        }

        val pageCount = response.headers()["X-Pagination-Page-Count"]?.toIntOrNull() ?: page
        val itemCount = response.headers()["X-Pagination-Item-Count"]?.toIntOrNull() ?: comments.size
        val selected = filterDisplayableComments(comments).map { toReviewModel(it, appContext) }

        cacheMutex.withLock {
            val cached = cache[cacheKey]
            cache[cacheKey] = TimedCache(
                pages = (cached?.pages.orEmpty() + (page to selected)),
                pageCount = pageCount,
                itemCount = itemCount,
                updatedAtMs = System.currentTimeMillis()
            )
        }

        return TraktCommentsPage(
            items = selected,
            currentPage = page,
            pageCount = pageCount,
            itemCount = itemCount
        )
    }

    private suspend fun resolveCommentsTarget(
        meta: Meta,
        fallbackItemId: String?,
        fallbackItemType: String?,
        targetEpisode: com.nuvio.tv.domain.model.Video?
    ): ResolvedCommentsTarget? {
        val type = resolveCommentsType(
            meta = meta,
            fallbackItemType = fallbackItemType,
            targetEpisode = targetEpisode
        ) ?: return null
        val directPathId = resolveDirectPathId(meta = meta, fallbackItemId = fallbackItemId)
        if (!directPathId.isNullOrBlank()) {
            return ResolvedCommentsTarget(
                type = type,
                pathId = directPathId,
                season = targetEpisode?.season,
                episode = targetEpisode?.episode
            )
        }

        val tmdbId = resolveTmdbCandidate(meta = meta, fallbackItemId = fallbackItemId) ?: return null
        val searchResponse = executeCommentsRequest { authHeader ->
            traktApi.searchById(
                authorization = authHeader,
                idType = "tmdb",
                id = tmdbId.toString(),
                type = type.apiValue
            )
        } ?: throw IllegalStateException("Trakt TMDB search request failed")

        if (!searchResponse.isSuccessful) {
            if (searchResponse.code() == 404) return null
            throw IllegalStateException("Failed to resolve Trakt id (${searchResponse.code()})")
        }

        val resolvedPathId = searchResponse.body()
            .orEmpty()
            .firstOrNull { it.type.equals(type.apiValue, ignoreCase = true) }
            ?.toTraktPathId(type)

        return resolvedPathId?.let {
            ResolvedCommentsTarget(
                type = type,
                pathId = it,
                season = targetEpisode?.season,
                episode = targetEpisode?.episode
            )
        }
    }

    private suspend fun <T> executeCommentsRequest(
        call: suspend (authorizationHeader: String?) -> Response<T>
    ): Response<T>? {
        val authState = traktAuthService.getCurrentAuthState()
        if (authState.isAuthenticated) {
            return traktAuthService.executeAuthorizedRequest { authHeader -> call(authHeader) }
        }
        CustomTrackingKeys.init(appContext)
        if (
            CustomTrackingKeys.publicTraktCommentsEnabled.value &&
            CustomTrackingKeys.effectiveTraktClientId(appContext).isNotBlank()
        ) {
            return call(null)
        }
        return null
    }

    private fun resolveCommentsType(
        meta: Meta,
        fallbackItemType: String?,
        targetEpisode: com.nuvio.tv.domain.model.Video?
    ): TraktCommentsType? {
        if (targetEpisode?.season != null && targetEpisode.episode != null) {
            return when (meta.type) {
                ContentType.SERIES, ContentType.TV -> TraktCommentsType.EPISODE
                else -> when (meta.apiType.trim().lowercase()) {
                    "series", "show", "tv", "tvshow" -> TraktCommentsType.EPISODE
                    else -> null
                }
            }
        }

        val normalizedType = listOf(meta.apiType, meta.rawType, fallbackItemType)
            .firstNotNullOfOrNull { value ->
                value?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            }

        return when (meta.type) {
            ContentType.MOVIE -> TraktCommentsType.MOVIE
            ContentType.SERIES, ContentType.TV -> TraktCommentsType.SHOW
            else -> when (normalizedType) {
                "movie" -> TraktCommentsType.MOVIE
                "series", "show", "tv", "tvshow" -> TraktCommentsType.SHOW
                else -> null
            }
        }
    }

    private fun resolveDirectPathId(meta: Meta, fallbackItemId: String?): String? {
        meta.imdbId?.takeIf { it.isNotBlank() }?.let { return it }

        val metaIds = parseContentIds(meta.id)
        metaIds.imdb?.takeIf { it.isNotBlank() }?.let { return it }
        metaIds.trakt?.let { return it.toString() }

        meta.slug?.takeIf { it.isNotBlank() }?.let { return it }

        val fallbackIds = parseContentIds(fallbackItemId)
        fallbackIds.imdb?.takeIf { it.isNotBlank() }?.let { return it }
        fallbackIds.trakt?.let { return it.toString() }

        return null
    }

    private fun resolveTmdbCandidate(meta: Meta, fallbackItemId: String?): Int? {
        val metaIds = parseContentIds(meta.id)
        if (metaIds.tmdb != null) return metaIds.tmdb

        return parseContentIds(fallbackItemId).tmdb
    }
}

internal fun filterDisplayableComments(comments: List<TraktCommentDto>): List<TraktCommentDto> {
    return comments.filter { !it.comment.isNullOrBlank() }
}

internal fun containsInlineSpoilers(comment: String?): Boolean {
    if (comment.isNullOrBlank()) return false
    return INLINE_SPOILER_REGEX.containsMatchIn(comment)
}

internal fun stripInlineSpoilerMarkup(comment: String?): String {
    if (comment.isNullOrBlank()) return ""
    return comment
        .replace(INLINE_SPOILER_TAG_REGEX, "")
        .replace(Regex("[\\t ]+"), " ")
        .trim()
}

internal fun TraktSearchResultDto.toTraktPathId(expectedType: TraktCommentsType): String? {
    val ids = when (expectedType) {
        TraktCommentsType.MOVIE -> movie?.ids
        TraktCommentsType.SHOW, TraktCommentsType.EPISODE -> show?.ids
    }
    return ids.toBestCommentsPathId()
}

internal fun TraktIdsDto?.toBestCommentsPathId(): String? {
    if (this == null) return null
    return when {
        !imdb.isNullOrBlank() -> imdb
        trakt != null -> trakt.toString()
        !slug.isNullOrBlank() -> slug
        else -> null
    }
}

private fun toReviewModel(dto: TraktCommentDto, appContext: android.content.Context): TraktCommentReview {
    val authorDisplayName = dto.user?.name
        ?.takeIf { it.isNotBlank() }
        ?: dto.user?.username
            ?.takeIf { it.isNotBlank() }
        ?: appContext.getString(com.nuvio.tv.R.string.trakt_user_fallback)

    return TraktCommentReview(
        id = dto.id,
        authorDisplayName = authorDisplayName,
        authorUsername = dto.user?.username?.takeIf { it.isNotBlank() },
        comment = stripInlineSpoilerMarkup(dto.comment),
        spoiler = dto.spoiler == true,
        containsInlineSpoilers = containsInlineSpoilers(dto.comment),
        review = dto.review == true,
        likes = dto.likes ?: 0,
        rating = dto.userStats?.rating,
        createdAt = dto.createdAt,
        updatedAt = dto.updatedAt
    )
}
