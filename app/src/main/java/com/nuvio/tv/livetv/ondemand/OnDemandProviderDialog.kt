package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.livetv.ui.focusedSecondaryTextColor
import com.nuvio.tv.livetv.ui.guideSurface
import com.nuvio.tv.livetv.ui.guideSurfaceVariant
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** For titles none of your addons know: the provider's own details, and Play. */
@Composable
internal fun ProviderDetailDialog(
    item: VodItem,
    viewModel: OnDemandViewModel,
    onDismiss: () -> Unit,
    /** [adult]: an adult title, played without saving its place (never in Continue watching). */
    onPlay: (url: String, title: String, poster: String?, season: Int?, episode: Int?, episodeName: String?, adult: Boolean) -> Unit,
    /** "Fix Match": pick the right title when it found the wrong one (or none). */
    onFixMatch: (() -> Unit)? = null,
    /** Opened from a Home card: "Remove from Home" / "Remove from Continue Watching" ([removeLabel]). */
    onRemoveFromHome: (() -> Unit)? = null,
    removeLabel: String = ""
) {
    // Modern Interface: the new title page (same data and actions).
    if (com.nuvio.tv.livetv.ui.ModernLook.on) {
        MuiProviderTitle(item, viewModel, onDismiss, onPlay, onFixMatch, onRemoveFromHome, removeLabel)
        return
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val canDownload by produceState(false, item.uid) {
        value = runCatching { vodDownloads(context).canSave(item) }.getOrDefault(false)
    }
    val download = rememberPlaylistDownloadAction()
    // Asked and answered, so a provider that gave nothing doesn't read "Loading details…" for good.
    var asked by remember(item.uid) { mutableStateOf(false) }
    var attempt by remember(item.uid) { mutableStateOf(0) }
    val info by produceState<VodInfo?>(initialValue = null, item.uid, attempt) { asked = false; value = viewModel.info(item); asked = true }
    val poster by produceState<String?>(initialValue = item.icon, item.uid) { viewModel.posterFor(item)?.let { value = it } }
    var season by remember { mutableStateOf<Int?>(null) }
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 760.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(
                modifier = Modifier.width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(guideSurface()),
                contentAlignment = Alignment.Center
            ) {
                val img = poster ?: info?.cover
                if (!img.isNullOrBlank()) AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.weight(1f)) {
                LiveText(OnDemandDatabase.displayTitle(item.name), size = 22.sp, weight = FontWeight.Bold, maxLines = 2)
                val meta = listOfNotNull(
                    item.year?.toString() ?: info?.releaseDate?.take(4),
                    info?.genre,
                    info?.durationText,
                    item.rating?.let { "★ $it" }
                ).joinToString("  ·  ")
                if (meta.isNotBlank()) LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                onFixMatch?.let { fix ->
                    Spacer(Modifier.height(8.dp))
                    DialogPill(stringResource(R.string.iptv_od_fix_match), selected = false, onClick = fix)
                }
                onRemoveFromHome?.let { remove ->
                    Spacer(Modifier.height(8.dp))
                    DialogPill(removeLabel, selected = false, onClick = remove)
                }
                Spacer(Modifier.height(8.dp))
                LiveText(info?.plot ?: if (info == null && !asked) stringResource(R.string.iptv_od_loading_details) else "", color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 6)
                Spacer(Modifier.height(12.dp))
                if (item.kind == VodKind.MOVIE) {
                    val versions by produceState<List<OnDemandRepository.Version>>(initialValue = emptyList(), item.uid) {
                        value = viewModel.versions(item)
                    }
                    if (versions.size > 1) {
                        // Several copies: pick one (best quality first).
                        LiveText(stringResource(R.string.iptv_od_choose_version), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        LazyColumn(modifier = Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(versions, key = { it.item.uid }) { v ->
                                ProviderPlayRow(
                                    download = if (canDownload) ({ download(PlaylistDownloadPick(v.item.uid)) }) else null,
                                    label = stringResource(R.string.iptv_od_play_version, v.label) + if (v.detail.isNotBlank()) "  —  ${v.detail}" else "",
                                    playModifier = if (v == versions.first()) Modifier.focusRequester(first) else Modifier
                                ) {
                                    scope.launch { val adult = viewModel.isAdult(item); viewModel.movieUrl(v.item)?.let { onPlay(it, item.name, poster, null, null, null, adult) } }
                                }
                            }
                        }
                    } else ProviderPlayRow(
                        label = stringResource(R.string.iptv_od_play),
                        playModifier = Modifier.focusRequester(first),
                        download = if (canDownload) ({ download(PlaylistDownloadPick(item.uid)) }) else null
                    ) {
                        scope.launch { val adult = viewModel.isAdult(item); viewModel.movieUrl(item)?.let { onPlay(it, item.name, poster, null, null, null, adult) } }
                    }
                } else {
                    val episodes = info?.episodes.orEmpty()
                    val seasons = episodes.map { it.season }.distinct()
                    val current = season ?: seasons.firstOrNull()
                    if (seasons.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { s ->
                                DialogPill(stringResource(R.string.iptv_od_season, s), s == current) { season = s }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyColumn(modifier = Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(episodes.filter { it.season == current }, key = { it.listKey }) { ep ->
                                ProviderPlayRow(
                                    label = "${ep.episode}.  ${ep.title}",
                                    playModifier = if (ep == episodes.firstOrNull { it.season == current }) Modifier.focusRequester(first) else Modifier,
                                    download = if (canDownload) ({
                                        download(PlaylistDownloadPick(item.uid, ep.season, ep.episode, ep.id))
                                    }) else null
                                ) {
                                    scope.launch { onPlay(ep.url, "${item.name} · S${ep.season}E${ep.episode}", poster, ep.season, ep.episode, ep.title, viewModel.isAdult(item)) }
                                }
                            }
                        }
                    } else if (info == null && (asked || attempt > 0)) {
                        // The provider couldn't be asked, which isn't the same as having no episodes.
                        LiveText(stringResource(if (asked) R.string.iptv_od_episodes_failed else R.string.iptv_od_loading_details), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        DialogPill(stringResource(R.string.action_retry), selected = false, focusRequester = first, onClick = { if (asked) attempt++ })
                    } else if (asked) {
                        LiveText(stringResource(R.string.iptv_od_no_episodes), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
                    }
                }
            }
        }
    }
    LaunchedEffect(info, asked) { delay(80); runCatching { first.requestFocus() } }
}

@Composable
private fun ProviderPlayRow(label: String, playModifier: Modifier, download: (() -> Unit)?, play: () -> Unit) {
    val playFocus = remember { FocusRequester() }
    val downloadFocus = remember { FocusRequester() }
    val showDownload = download != null && downloadButtonShown()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MenuItem(label, Modifier.weight(1f).then(playModifier).focusRequester(playFocus)
            .focusProperties { if (showDownload) right = downloadFocus }, onClick = play)
        if (showDownload) {
            DialogPill(stringResource(R.string.iptv_od_download), selected = false, focusRequester = downloadFocus,
                modifier = Modifier.focusProperties { left = playFocus }, onClick = { download?.invoke() })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialogPill(label: String, selected: Boolean, icon: Boolean = false, focusRequester: FocusRequester? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused = focused, idle = if (selected) guideSurfaceVariant() else Color.Transparent)
    val shape = RoundedCornerShape(50)
    Row(
        modifier = (if (focusRequester != null) modifier.focusRequester(focusRequester) else modifier)
            .clip(shape)
            .background(colors.background)
            .border(1.dp, if (focused) colors.border else NuvioTheme.colors.Border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon) {
            Icon(Icons.Default.Search, contentDescription = null, tint = colors.text, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        LiveText(label, color = colors.text, size = 14.sp, weight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
