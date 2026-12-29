package com.nuvio.tv.ui.screens.detail

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsSectionLabel
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class TvDetailSectionKey(
    val storageKey: String,
    val title: String,
    val description: String
) {
    EPISODES(
        storageKey = "episodes",
        title = "Episodes",
        description = "Season tabs and episode cards for shows"
    ),
    CAST_AND_RELATED(
        storageKey = "cast_and_related",
        title = "Cast, Trailers & More Like This",
        description = "Tabbed row with cast, recommendations, trailers, and ratings"
    ),
    COLLECTION(
        storageKey = "collection",
        title = "Collection",
        description = "Movie or franchise collection row when shown separately"
    ),
    COMMENTS(
        storageKey = "comments",
        title = "Comments",
        description = "Trakt comments and TMDB reviews"
    ),
    DETAILS(
        storageKey = "details",
        title = "Show / Movie Details",
        description = "Status, Release Info, Runtime, Certification, Country, Language"
    ),
    COMPANIES(
        storageKey = "companies",
        title = "Networks & Production",
        description = "TV network and studio logo rows"
    );

    companion object {
        fun fromStorageKey(key: String): TvDetailSectionKey? =
            entries.firstOrNull { it.storageKey == key }
    }
}

internal data class TvDetailSectionPref(
    val key: TvDetailSectionKey,
    val enabled: Boolean = true
)

internal object TvDetailSectionOrderStore {
    private const val PREFS_NAME = "nuvio_tv_detail_sections"
    private const val KEY_ORDER = "order_v1"

    private val defaultPrefs: List<TvDetailSectionPref> =
        TvDetailSectionKey.entries.map { TvDetailSectionPref(it, enabled = true) }

    private val _prefs = MutableStateFlow(defaultPrefs)
    val prefs: StateFlow<List<TvDetailSectionPref>> = _prefs.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ORDER, null)
            .orEmpty()
        _prefs.value = parse(raw)
    }

    fun moveUp(context: Context, index: Int) {
        ensureLoaded(context)
        val current = _prefs.value.toMutableList()
        if (index <= 0 || index >= current.size) return
        val item = current.removeAt(index)
        current.add(index - 1, item)
        save(context, current)
    }

    fun moveDown(context: Context, index: Int) {
        ensureLoaded(context)
        val current = _prefs.value.toMutableList()
        if (index < 0 || index >= current.lastIndex) return
        val item = current.removeAt(index)
        current.add(index + 1, item)
        save(context, current)
    }

    fun toggleEnabled(context: Context, key: TvDetailSectionKey) {
        ensureLoaded(context)
        val updated = _prefs.value.map { pref ->
            if (pref.key == key) pref.copy(enabled = !pref.enabled) else pref
        }
        save(context, updated)
    }

    fun reset(context: Context) {
        save(context, defaultPrefs)
    }

    private fun save(context: Context, next: List<TvDetailSectionPref>) {
        _prefs.value = next
        val serialized = next.joinToString(",") { "${it.key.storageKey}:${if (it.enabled) 1 else 0}" }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ORDER, serialized)
            .apply()
    }

    private fun parse(raw: String): List<TvDetailSectionPref> {
        if (raw.isBlank()) return defaultPrefs
        val seen = LinkedHashSet<TvDetailSectionKey>()
        val result = mutableListOf<TvDetailSectionPref>()
        for (token in raw.split(",")) {
            val parts = token.split(":")
            val key = TvDetailSectionKey.fromStorageKey(parts.getOrNull(0).orEmpty().trim()) ?: continue
            if (!seen.add(key)) continue
            val enabled = parts.getOrNull(1) != "0"
            result += TvDetailSectionPref(key = key, enabled = enabled)
        }
        for (key in TvDetailSectionKey.entries) {
            if (seen.add(key)) {
                result += TvDetailSectionPref(key = key, enabled = true)
            }
        }
        return result
    }
}

internal fun hasDetailAdditionalInfo(meta: Meta): Boolean =
    !meta.status.isNullOrBlank() ||
        !meta.releaseInfo.isNullOrBlank() ||
        !meta.runtime.isNullOrBlank() ||
        !meta.ageRating.isNullOrBlank() ||
        !meta.country.isNullOrBlank() ||
        !meta.language.isNullOrBlank()

@Composable
internal fun DetailAdditionalInfoSection(
    meta: Meta,
    isSeries: Boolean,
    modifier: Modifier = Modifier,
    sectionFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    val title = if (isSeries) "Show Details" else "Movie Details"
    val rows = remember(meta.status, meta.releaseInfo, meta.runtime, meta.ageRating, meta.country, meta.language, isSeries) {
        buildList {
            meta.status?.trim()?.takeIf { it.isNotEmpty() }?.let { status ->
                add("Status" to formatTvMediaStatus(status))
            }
            meta.releaseInfo?.trim()?.takeIf { it.isNotEmpty() }?.let { releaseInfo ->
                add("Release Info" to releaseInfo)
            }
            meta.runtime?.trim()?.takeIf { it.isNotEmpty() }?.let { runtime ->
                add("Runtime" to formatTvRuntime(runtime))
            }
            meta.ageRating?.trim()?.takeIf { it.isNotEmpty() }?.let { cert ->
                add("Certification" to cert)
            }
            meta.country?.trim()?.takeIf { it.isNotEmpty() }?.let { country ->
                add("Origin Country" to country)
            }
            meta.language?.trim()?.takeIf { it.isNotEmpty() }?.let { lang ->
                add("Original Language" to lang.uppercase())
            }
        }
    }
    if (rows.isEmpty()) return

    var isFocused by remember { mutableStateOf(false) }
    val cardShape = remember { RoundedCornerShape(14.dp) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = NuvioTheme.colors.TextPrimary
        )
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .then(
                    if (sectionFocusRequester != null) Modifier.focusRequester(sectionFocusRequester) else Modifier
                )
                .focusProperties {
                    if (upFocusRequester != null) up = upFocusRequester
                    if (downFocusRequester != null) down = downFocusRequester
                }
                .onFocusChanged { isFocused = it.isFocused }
                .background(
                    color = if (isFocused) NuvioTheme.colors.BackgroundCard.copy(alpha = 0.65f) else Color.Transparent,
                    shape = cardShape
                )
                .then(
                    if (isFocused) {
                        Modifier.border(
                            border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                            shape = cardShape
                        )
                    } else {
                        Modifier
                    }
                )
                .focusable()
                .padding(horizontal = if (isFocused) 16.dp else 0.dp, vertical = if (isFocused) 8.dp else 0.dp)
        ) {
            rows.forEachIndexed { index, (label, value) ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.width(176.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NuvioTheme.colors.TextPrimary.copy(alpha = 0.8f),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = value,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NuvioTheme.colors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Start,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (index < rows.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.10f))
                        )
                    }
                }
            }
        }
    }
}

private fun formatTvMediaStatus(raw: String): String =
    raw.replace('_', ' ')
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar(Char::uppercase)
        }

private fun formatTvRuntime(raw: String): String {
    val mins = raw.filter { it.isDigit() }.toIntOrNull() ?: return raw
    if (mins <= 0) return raw
    val h = mins / 60
    val m = mins % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DetailSectionsOrderSettings() {
    val context = LocalContext.current
    LaunchedEffect(context) {
        TvDetailSectionOrderStore.ensureLoaded(context)
    }
    val prefs by TvDetailSectionOrderStore.prefs.collectAsState()
    var showDialog by remember { mutableStateOf(false) }

    SettingsSectionLabel(text = "Detail Page Sections")
    SettingsActionRow(
        title = "Arrange details sections",
        subtitle = "Reorder or hide Episodes, Cast & Related, Comments, Show/Movie Details, and Networks (like Nuvio Desktop).",
        value = "${prefs.count { it.enabled }}/${prefs.size} visible",
        onClick = { showDialog = true }
    )

    if (showDialog) {
        NuvioDialog(
            onDismiss = { showDialog = false },
            title = "Arrange Details Sections",
            subtitle = "Choose which sections appear on the Details page and in what order.",
            width = 760.dp,
            suppressFirstKeyUp = false
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                prefs.forEachIndexed { index, pref ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                NuvioTheme.colors.BackgroundElevated,
                                androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pref.key.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = NuvioTheme.colors.TextPrimary
                            )
                            Text(
                                text = pref.key.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { TvDetailSectionOrderStore.toggleEnabled(context, pref.key) }
                        ) {
                            Text(if (pref.enabled) "Shown" else "Hidden")
                        }
                        Button(
                            onClick = { TvDetailSectionOrderStore.moveUp(context, index) },
                            enabled = index > 0
                        ) {
                            Text("Up")
                        }
                        Button(
                            onClick = { TvDetailSectionOrderStore.moveDown(context, index) },
                            enabled = index < prefs.lastIndex
                        ) {
                            Text("Down")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    Button(onClick = { TvDetailSectionOrderStore.reset(context) }) {
                        Text("Reset Order")
                    }
                    Button(onClick = { showDialog = false }) {
                        Text("Done")
                    }
                }
            }
        }
    }
}
