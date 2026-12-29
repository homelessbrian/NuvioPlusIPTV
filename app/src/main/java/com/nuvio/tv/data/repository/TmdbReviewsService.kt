package com.nuvio.tv.data.repository

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.domain.model.CommentSource
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.TraktCommentReview
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TMDB_REVIEWS_CACHE_TTL_MS = 10 * 60_000L

@Singleton
class TmdbReviewsService @Inject constructor(
    private val tmdbApi: TmdbApi,
    private val tmdbService: TmdbService
) {
    private data class CachedReviews(
        val items: List<TraktCommentReview>,
        val updatedAtMs: Long
    )

    private val cacheMutex = Mutex()
    private val cache = mutableMapOf<String, CachedReviews>()

    suspend fun getReviews(meta: Meta): List<TraktCommentReview> {
        val apiKey = BuildConfig.TMDB_API_KEY.trim()
        if (apiKey.isBlank()) return emptyList()

        val mediaType = when (meta.type) {
            ContentType.MOVIE -> "movie"
            ContentType.SERIES, ContentType.TV -> "tv"
            else -> when (meta.apiType.trim().lowercase()) {
                "movie", "film" -> "movie"
                "series", "show", "tv", "tvshow" -> "tv"
                else -> return emptyList()
            }
        }

        val tmdbId = runCatching {
            tmdbService.ensureTmdbId(meta.id, mediaType)?.toIntOrNull()
        }.getOrNull() ?: return emptyList()

        val cacheKey = "$mediaType|$tmdbId"
        cacheMutex.withLock {
            val cached = cache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.updatedAtMs <= TMDB_REVIEWS_CACHE_TTL_MS) {
                return cached.items
            }
        }

        val response = runCatching {
            if (mediaType == "movie") {
                tmdbApi.getMovieReviews(movieId = tmdbId, apiKey = apiKey, page = 1)
            } else {
                tmdbApi.getTvReviews(tvId = tmdbId, apiKey = apiKey, page = 1)
            }
        }.getOrNull() ?: return emptyList()

        if (!response.isSuccessful) return emptyList()

        val items = response.body()?.results.orEmpty()
            .filter { !it.content.isNullOrBlank() }
            .mapIndexed { idx, dto ->
                val displayName = dto.authorDetails?.name?.takeIf { it.isNotBlank() }
                    ?: dto.author?.takeIf { it.isNotBlank() }
                    ?: dto.authorDetails?.username?.takeIf { it.isNotBlank() }
                    ?: "TMDB User"
                val username = dto.authorDetails?.username?.takeIf { it.isNotBlank() }
                val rating = dto.authorDetails?.rating?.roundToInt()?.takeIf { it in 1..10 }
                val stableId = -(abs(dto.id.hashCode().toLong()) + 1_000_000L + idx.toLong())
                TraktCommentReview(
                    id = stableId,
                    authorDisplayName = displayName,
                    authorUsername = username,
                    comment = dto.content.orEmpty().trim(),
                    spoiler = false,
                    containsInlineSpoilers = false,
                    review = true,
                    likes = 0,
                    rating = rating,
                    createdAt = dto.createdAt,
                    updatedAt = dto.updatedAt,
                    source = CommentSource.TMDB
                )
            }

        cacheMutex.withLock {
            cache[cacheKey] = CachedReviews(items = items, updatedAtMs = System.currentTimeMillis())
        }
        return items
    }
}
