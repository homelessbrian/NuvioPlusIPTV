package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.pm.PackageManager
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeOpeningCatalogCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun boundedRowsAreAvailableOnlyForTheSameAccountProfileAndInputs() = runTest {
        val features = mockk<PackageManager> {
            every { hasSystemFeature(PackageManager.FEATURE_LEANBACK) } returns true
        }
        val context = mockk<Context> {
            every { cacheDir } returns temp.root
            every { packageManager } returns features
        }
        val authState = MutableStateFlow<AuthState>(AuthState.FullAccount("first", ""))
        val auth = mockk<AuthManager> { every { this@mockk.authState } returns authState }
        mockkObject(MemoryBudget)
        try {
            every { MemoryBudget.isLowRamTier } returns true
            val cache = HomeOpeningCatalogCache(context, auth, Moshi.Builder().add(KotlinJsonAdapterFactory()).build())
            val key = checkNotNull(cache.key(1, "catalog-and-locale"))
            val item = MetaPreview(
                id = "sample", type = ContentType.MOVIE, name = "Sample", poster = null,
                posterShape = PosterShape.POSTER, background = null, logo = null,
                description = null, releaseInfo = null, imdbRating = null, genres = emptyList()
            )
            val rows = List(4) { index ->
                CatalogRow("demo", "Demo", "https://example.invalid", "row-$index", "Row",
                    ContentType.MOVIE, items = List(40) { item.copy(id = "sample-$it") }, hasMore = true)
            }
            cache.write(key, rows)
            val opened = cache.read(key)
            assertEquals(2, opened.size)
            assertEquals(rows[0].items.take(16), opened[0].items)
            assertFalse(opened[0].hasMore)
            assertTrue(cache.read(checkNotNull(cache.key(2, "catalog-and-locale"))).isEmpty())
            assertTrue(cache.read(checkNotNull(cache.key(1, "changed-inputs"))).isEmpty())
            authState.value = AuthState.FullAccount("second", "")
            assertTrue(cache.read(key).isEmpty())
            assertTrue(cache.read(checkNotNull(cache.key(1, "catalog-and-locale"))).isEmpty())
        } finally {
            unmockkObject(MemoryBudget)
        }
    }
}
