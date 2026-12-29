@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.calendar.keepFocusIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiItem
import com.nuvio.tv.livetv.mui.MuiMenu
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.MuiScale
import com.nuvio.tv.livetv.mui.muiScreenBackground
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The provider's own title page in the Modern Interface (the "On Demand series page" board): the picture behind, the
 * title, plot and buttons on the left, the copies chip, and for a series the seasons and episode cards along the bottom.
 * Same data and actions as the classic dialog ([ProviderDetailDialog]): OK on a card plays it, hold OK downloads it.
 */
@Composable
internal fun MuiProviderTitle(
    item: VodItem,
    viewModel: OnDemandViewModel,
    onDismiss: () -> Unit,
    onPlay: (url: String, title: String, poster: String?, season: Int?, episode: Int?, episodeName: String?, adult: Boolean) -> Unit,
    onFixMatch: (() -> Unit)?,
    onRemoveFromHome: (() -> Unit)?,
    removeLabel: String,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val downloadButton = downloadButtonShown()
    val canDownload by produceState(false, item.uid) {
        value = runCatching { vodDownloads(context).canSave(item) }.getOrDefault(false)
    }
    val download = rememberPlaylistDownloadAction()
    // Asked and answered, so a provider that gave nothing doesn't read "Loading details…" for good.
    var asked by remember(item.uid) { mutableStateOf(false) }
    var attempt by remember(item.uid) { mutableStateOf(0) }
    val info by produceState<VodInfo?>(initialValue = null, item.uid, attempt) { asked = false; value = viewModel.info(item); asked = true }
    val poster by produceState<String?>(initialValue = item.icon, item.uid) { viewModel.posterFor(item)?.let { value = it } }
    val isMovie = item.kind == VodKind.MOVIE
    val versions by produceState(emptyList<OnDemandRepository.Version>(), item.uid) {
        if (isMovie) value = viewModel.versions(item)
    }
    var picked by remember(item.uid) { mutableIntStateOf(0) }
    var copiesOpen by remember { mutableStateOf(false) }
    var season by remember { mutableStateOf<Int?>(null) }
    val first = remember { FocusRequester() }
    val chosen = versions.getOrNull(picked)?.item ?: item
    val playFrom = stringResource(R.string.mui_od_playing_from)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MuiTheme {
            MuiScale(1280f) {
                Box(Modifier.fillMaxSize().muiScreenBackground()) {
                    val picture = info?.backdrop?.takeIf { it.isNotBlank() } ?: poster?.takeIf { it.isNotBlank() } ?: info?.cover?.takeIf { it.isNotBlank() }
                    if (picture != null) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        // Fades into the page's background on the left and at the bottom, where the text sits.
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.95f), Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.2f))), blendMode = BlendMode.DstOut)
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)), startY = 300f), blendMode = BlendMode.DstOut)
                        })
                    Column(Modifier.padding(start = 56.dp, top = 48.dp).width(600.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        MuiText(OnDemandDatabase.displayTitle(item.name), size = 40, strong = true, maxLines = 2)
                        val meta = listOfNotNull(
                            item.year?.toString() ?: info?.releaseDate?.take(4),
                            info?.genre,
                            info?.durationText,
                            item.rating?.let { "★ $it" },
                        ).joinToString("  ·  ")
                        if (meta.isNotBlank()) MuiText(meta, size = 15, color = Mui.Dim)
                        MuiText(
                            info?.plot ?: if (info == null && !asked) stringResource(R.string.iptv_od_loading_details) else "",
                            size = 15, color = Mui.Dim, maxLines = 4,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                            if (isMovie) {
                                MuiPill(
                                    text = stringResource(R.string.iptv_od_play), selected = true, requester = first,
                                    vector = Icons.Filled.PlayArrow, height = 46.dp,
                                    onClick = {
                                        scope.launch {
                                            val adult = viewModel.isAdult(item)
                                            viewModel.movieUrl(chosen)?.let { onPlay(it, item.name, poster, null, null, null, adult) }
                                        }
                                    },
                                )
                                if (canDownload && downloadButton) MuiPill(
                                    text = stringResource(R.string.iptv_od_download), selected = false, height = 46.dp,
                                    onClick = { download(PlaylistDownloadPick(chosen.uid)) },
                                )
                            }
                            onFixMatch?.let { fix -> MuiPill(text = stringResource(R.string.iptv_od_fix_match), selected = false, height = 46.dp, onClick = fix) }
                            onRemoveFromHome?.let { remove -> MuiPill(text = removeLabel, selected = false, height = 46.dp, onClick = remove) }
                        }
                        if (isMovie && versions.size > 1) {
                            val v = versions[picked.coerceIn(0, versions.lastIndex)]
                            MuiPill(
                                text = "$playFrom  ${v.label}" + (if (v.detail.isNotBlank()) " · ${v.detail}" else "") +
                                    "   ·   " + stringResource(R.string.mui_od_copies, versions.size),
                                selected = false, height = 38.dp,
                                onClick = { copiesOpen = true },
                            )
                        }
                    }
                    if (!isMovie) {
                        val episodes = info?.episodes.orEmpty()
                        val seasons = episodes.map { it.season }.distinct()
                        val current = season ?: seasons.firstOrNull()
                        Column(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 36.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (seasons.isNotEmpty()) {
                                LazyRow(contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(seasons) { s ->
                                        MuiPill(text = stringResource(R.string.iptv_od_season, s), selected = s == current, height = 36.dp, onClick = { season = s })
                                    }
                                }
                                val list = episodes.filter { it.season == current }
                                LazyRow(Modifier.keepFocusIn(right = true), contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    items(list, key = { it.listKey }) { ep ->
                                        MuiFocusBox(
                                            Modifier.width(262.dp).then(if (ep == list.firstOrNull()) Modifier.focusRequester(first) else Modifier),
                                            shape = RoundedCornerShape(14.dp), scale = 1f, fill = Mui.Raised,
                                            onLong = if (canDownload) ({ download(PlaylistDownloadPick(item.uid, ep.season, ep.episode, ep.id)) }) else null,
                                            onClick = {
                                                scope.launch {
                                                    onPlay(ep.url, "${item.name} · S${ep.season}E${ep.episode}", poster, ep.season, ep.episode, ep.title, viewModel.isAdult(item))
                                                }
                                            },
                                        ) { _ ->
                                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(bottom = 12.dp)) {
                                                Box(Modifier.fillMaxWidth().height(120.dp).background(Mui.Raised)) {
                                                    if (!ep.image.isNullOrBlank()) AsyncImage(model = ep.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                }
                                                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    MuiText(ep.title, size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                                                    MuiText("S${ep.season} E${ep.episode}", size = 12, color = Mui.Dim)
                                                }
                                            }
                                        }
                                    }
                                }
                                if (canDownload) MuiText(stringResource(R.string.mui_od_hold_download), size = 12, color = Mui.Dim, modifier = Modifier.padding(horizontal = 56.dp))
                            } else if (info == null && (asked || attempt > 0)) {
                                // The provider couldn't be asked, which isn't the same as having no episodes.
                                MuiText(stringResource(if (asked) R.string.iptv_od_episodes_failed else R.string.iptv_od_loading_details), size = 15, color = Mui.Dim, modifier = Modifier.padding(horizontal = 56.dp))
                                MuiPill(
                                    text = stringResource(R.string.action_retry), selected = false, requester = first, height = 46.dp,
                                    modifier = Modifier.padding(horizontal = 56.dp), onClick = { if (asked) attempt++ },
                                )
                            } else if (asked) {
                                MuiText(stringResource(R.string.iptv_od_no_episodes), size = 15, color = Mui.Dim, modifier = Modifier.padding(horizontal = 56.dp))
                            }
                        }
                    }
                    if (copiesOpen) {
                        MuiMenu(
                            title = stringResource(R.string.iptv_od_choose_version),
                            subtitle = stringResource(R.string.iptv_od_provider_more_than_once),
                            items = versions.mapIndexed { i, v ->
                                MuiItem(v.label, hint = v.detail.takeIf { it.isNotBlank() }, selected = i == picked) { picked = i; copiesOpen = false }
                            },
                            focusIndex = picked,
                            onClose = { copiesOpen = false },
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(info, asked) { delay(80); runCatching { first.requestFocus() } }
}
