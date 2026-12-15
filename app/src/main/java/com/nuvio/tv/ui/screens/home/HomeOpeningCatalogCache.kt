package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.util.AtomicFile
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first few real Home rows. The normal Home pipeline still applies every display filter. */
@Singleton
class HomeOpeningCatalogCache @Inject constructor(
    @ApplicationContext context: Context,
    private val auth: AuthManager,
    moshi: Moshi
) {
    private val directory = File(context.cacheDir, "home-opening")
    private val television = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    private val rowsAdapter by lazy {
        moshi.adapter<List<CatalogRow>>(Types.newParameterizedType(List::class.java, CatalogRow::class.java))
    }

    internal data class Key(val profileId: Int, val owner: String, val digest: String)

    internal fun isEnabled(): Boolean = television && MemoryBudget.isLowRamTier

    internal fun key(profileId: Int, inputs: String): Key? {
        if (!isEnabled()) return null
        val owner = owner() ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("2\n$owner\n$profileId\n$inputs".toByteArray())
            .toHexString()
        return Key(profileId, owner, digest)
    }

    internal fun belongsToCurrentAccount(key: Key): Boolean = owner() == key.owner

    internal suspend fun read(key: Key): List<CatalogRow> = withContext(Dispatchers.IO) {
        if (!belongsToCurrentAccount(key)) return@withContext emptyList()
        synchronized(this@HomeOpeningCatalogCache) {
            runCatching {
                val file = file(key)
                val age = System.currentTimeMillis() - file.baseFile.lastModified()
                if (age !in 0..MAX_AGE_MS || file.baseFile.length() !in 1..MAX_BYTES) return@runCatching emptyList()
                file.openRead().bufferedReader().use { reader ->
                    if (reader.readLine() != key.digest) emptyList()
                    else rowsAdapter.fromJson(reader.readText()).orEmpty().take(MAX_ROWS)
                }
            }.getOrDefault(emptyList())
        }
    }

    internal fun boundedRow(row: CatalogRow): CatalogRow =
        row.copy(items = row.items.take(MAX_ITEMS), hasMore = false)

    internal suspend fun write(key: Key, rows: List<CatalogRow>) = withContext(Dispatchers.IO) {
        if (!belongsToCurrentAccount(key)) return@withContext
        synchronized(this@HomeOpeningCatalogCache) {
            val payload = rows.asSequence().filter { it.items.isNotEmpty() }.take(MAX_ROWS)
                .map(::boundedRow).toList()
            runCatching {
                val bytes = (key.digest + "\n" + rowsAdapter.toJson(payload)).toByteArray()
                if (bytes.size > MAX_BYTES) return@runCatching
                directory.mkdirs()
                val file = file(key)
                val output = file.startWrite()
                try {
                    output.write(bytes)
                    file.finishWrite(output)
                } catch (error: Exception) {
                    file.failWrite(output)
                    throw error
                }
            }
        }
        Unit
    }

    private fun owner(): String? = when (val state = auth.authState.value) {
        AuthState.Loading -> null
        AuthState.SignedOut -> "local"
        is AuthState.FullAccount -> state.userId
    }

    private fun file(key: Key) = AtomicFile(File(directory, "profile-${key.profileId}.json"))

    internal companion object {
        const val MAX_ROWS = 2
        private const val MAX_ITEMS = 16
        private const val MAX_BYTES = 192L * 1024
        private const val MAX_AGE_MS = 12L * 60 * 60 * 1000
    }
}
