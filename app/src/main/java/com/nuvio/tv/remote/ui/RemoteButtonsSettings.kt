@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.remote.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Undo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.remote.RemoteAction
import com.nuvio.tv.remote.RemoteButton
import com.nuvio.tv.remote.RemoteButtonCapture
import com.nuvio.tv.remote.RemoteCaptureIssue
import com.nuvio.tv.remote.RemoteCatalog
import com.nuvio.tv.remote.RemoteConfiguration
import com.nuvio.tv.remote.RemoteDefaultBinding
import com.nuvio.tv.remote.RemoteExtraButton
import com.nuvio.tv.remote.RemoteInputOwner
import com.nuvio.tv.remote.RemoteMutationResult
import com.nuvio.tv.remote.RemotePress
import com.nuvio.tv.remote.RemoteScreen
import com.nuvio.tv.remote.RemoteStoreError
import com.nuvio.tv.remote.helper.AppButtons
import com.nuvio.tv.remote.host.RemoteHostDefaults
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsDetailHeader
import com.nuvio.tv.ui.screens.settings.SettingsGroupCard
import com.nuvio.tv.ui.screens.settings.settingsRowShape
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class GuidePane { SCREEN, ACTIONS, REVIEW, CHECK, RESET, RENAME, FIND, FIND_CONFIRM, ADD, APP_HELPER }
internal enum class GuideCapturePurpose { ADD, FIND, REPLACEMENT }

internal data class RemoteEditDraft(
    val screen: RemoteScreen,
    val press: RemotePress,
    val button: RemoteButton,
    val before: RemoteConfiguration,
    val after: RemoteConfiguration,
    val revision: Long,
    val defaults: List<RemoteDefaultBinding>
)

private const val FIRST_BUTTON_ROW = 4

private fun cellKey(button: RemoteButton, press: RemotePress) = "${button.identity}|${press.name}"

/**
 * Settings › Remote buttons: one list of every button with its Press and Hold actions for the
 * chosen screen. OK on an action opens the picker; picking saves straight away (with Undo), and only
 * asks first when the change would leave a feature without a button.
 */
@Composable
fun RemoteButtonsSettingsContent(
    initialFocusRequester: FocusRequester? = null,
    viewModel: RemoteGuideViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val store = viewModel.store
    val state by store.state.collectAsStateWithLifecycle()
    val settings by viewModel.liveSettings.collectAsStateWithLifecycle()
    val helperRunning by AppButtons.running.collectAsStateWithLifecycle()
    val router = remember(context) { (context.remoteActivity() as? RemoteInputOwner)?.remoteInputRouter }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val helperAvailable = remember(context) { AppButtons.isAvailable(context) }

    var screen by rememberSaveable { mutableStateOf(RemoteScreen.LIVE_TV) }
    var pane by remember { mutableStateOf<GuidePane?>(null) }
    var draft by remember { mutableStateOf<RemoteEditDraft?>(null) }
    var allScreens by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<RemoteButton?>(null) }
    var pendingFound by remember { mutableStateOf<RemoteButton?>(null) }
    var capture by remember { mutableStateOf<RemoteButtonCapture?>(null) }
    var capturePurpose by remember { mutableStateOf<GuideCapturePurpose?>(null) }
    var captureAction by remember { mutableStateOf<RemoteAction?>(null) }
    var captureTimedOut by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var focusTarget by remember { mutableStateOf<String?>(null) }
    // Set when a button sent Nuvio to the background while it was listening (Android used it first).
    var escapedPurpose by remember { mutableStateOf<GuideCapturePurpose?>(null) }
    // Set when the user went to Android settings to turn the helper on.
    var waitingForHelper by remember { mutableStateOf<GuideCapturePurpose?>(null) }
    var helperFromPrompt by remember { mutableStateOf(false) }
    var promptPurpose by remember { mutableStateOf<GuideCapturePurpose?>(null) }
    var helperNote by remember { mutableStateOf<String?>(null) }
    // Set when the user went to Android settings to turn the helper on (either flow).
    var wentToHelperSettings by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val firstFocus = initialFocusRequester ?: remember { FocusRequester() }
    val findFocus = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }
    val helperFocus = remember { FocusRequester() }
    val checkFocus = remember { FocusRequester() }
    val resetFocus = remember { FocusRequester() }
    val cellFocus = remember { mutableMapOf<String, FocusRequester>() }
    fun cellRequester(key: String) = cellFocus.getOrPut(key) { FocusRequester() }

    fun defaultsFor(target: RemoteScreen): List<RemoteDefaultBinding> {
        val fallback = when (target) {
            RemoteScreen.LIVE_TV -> RemoteHostDefaults.live(settings)
            RemoteScreen.MOVIE -> RemoteHostDefaults.movie()
            else -> RemoteCatalog.defaults(target)
        }
        return router?.defaultsFor(target, fallback) ?: fallback
    }
    val defaults = defaultsFor(screen)
    val configuration = state.configuration
    val extras = configuration.guideExtraButtons()
    val buttons = (RemoteCatalog.standardButtons + extras.map { it.button }).distinctBy { it.identity }
    val visibleError = when (state.error) {
        RemoteStoreError.LOAD_FAILED -> context.getString(R.string.remote_guide_load_failed)
        RemoteStoreError.SAVE_FAILED -> context.getString(R.string.remote_guide_save_failed)
        null -> null
    }

    fun actionTitle(action: RemoteAction?, target: RemoteScreen, press: RemotePress, button: RemoteButton): String = when {
        action != null -> context.getString(action.titleRes(target))
        press == RemotePress.ONCE -> navigationTitle(target, button)?.let(context::getString) ?: context.getString(R.string.remote_buttons_normal)
        else -> context.getString(R.string.remote_buttons_normal)
    }
    fun mutationMessage(result: RemoteMutationResult, success: String) {
        status = when (result) {
            RemoteMutationResult.SAVED, RemoteMutationResult.UNCHANGED -> success
            RemoteMutationResult.STALE -> context.getString(R.string.remote_guide_stale)
            RemoteMutationResult.INVALID -> context.getString(R.string.remote_guide_invalid)
            RemoteMutationResult.FAILED -> context.getString(R.string.remote_guide_save_failed)
        }
    }
    fun perform(success: String, operation: suspend () -> RemoteMutationResult) {
        if (busy) return
        busy = true
        scope.launch {
            try { mutationMessage(operation(), success) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = context.getString(R.string.remote_guide_save_failed) }
            finally { busy = false }
        }
    }
    fun closePane() {
        if (capture != null) { capture?.cancel(); return }
        val was = pane
        val editing = draft
        if (was == GuidePane.RENAME) renameTarget?.let { focusTarget = cellKey(it, RemotePress.ONCE) }
        if (was == GuidePane.ACTIONS || was == GuidePane.REVIEW) editing?.let { focusTarget = cellKey(it.button, it.press) }
        if (was == GuidePane.FIND_CONFIRM) focusTarget = "find"
        if (was == GuidePane.CHECK) focusTarget = "check"
        if (was == GuidePane.RESET) focusTarget = "reset"
        if (was == GuidePane.APP_HELPER) focusTarget = if (helperFromPrompt) "add" else "helper"
        pane = null; draft = null; renameTarget = null; pendingFound = null; helperNote = null; wentToHelperSettings = false
    }
    fun saveDraft() {
        val editing = draft ?: return
        if (busy) return
        if (editing.defaults != defaultsFor(editing.screen)) {
            status = context.getString(R.string.remote_guide_stale); pane = null; draft = null; return
        }
        busy = true
        scope.launch {
            try {
                val result = store.applyConfiguration(editing.after, editing.revision)
                val name = remoteButtonName(context, editing.button, editing.after)
                val now = RemoteCatalog.effectiveAction(editing.after, editing.screen, editing.press, editing.button, editing.defaults)
                val screens = RemoteScreen.entries.count { target ->
                    editing.after.bindings.filter { it.screen == target && it.press == editing.press && it.button.canonical() == editing.button.canonical() } !=
                        editing.before.bindings.filter { it.screen == target && it.press == editing.press && it.button.canonical() == editing.button.canonical() }
                }
                val restored = editing.after.bindings.none {
                    it.screen == editing.screen && it.press == editing.press && it.button.canonical() == editing.button.canonical()
                }
                mutationMessage(result, when {
                    restored -> context.getString(R.string.remote_buttons_restored, name)
                    screens > 1 -> context.getString(R.string.remote_buttons_saved_more, screens, name, actionTitle(now, editing.screen, editing.press, editing.button))
                    else -> context.getString(R.string.remote_buttons_saved, name, actionTitle(now, editing.screen, editing.press, editing.button))
                })
                focusTarget = cellKey(editing.button, editing.press)
                pane = null; draft = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = context.getString(R.string.remote_guide_save_failed) }
            finally { busy = false }
        }
    }
    fun chooseAction(chosen: RemoteAction?) {
        val editing = draft ?: return
        val original = RemoteCatalog.defaultAction(editing.screen, editing.press, editing.button, editing.defaults)
        // Picking the original action is the same as putting the button back to normal.
        val action = chosen?.takeIf { it != original }
        var after = editing.before.withBinding(editing.screen, editing.press, editing.button, action)
        if (allScreens && action != null) {
            RemoteScreen.entries.filter { it != editing.screen }.forEach { other ->
                if (action !in RemoteCatalog.supportedActions(other) || RemoteCatalog.isProtected(other, editing.button)) return@forEach
                val otherDefaults = defaultsFor(other)
                val candidate = after.withBinding(other, editing.press, editing.button,
                    action.takeIf { it != RemoteCatalog.defaultAction(other, editing.press, editing.button, otherDefaults) })
                // Never quietly take another screen's only button for a feature.
                if (RemoteCatalog.lostActions(after, candidate, other, otherDefaults).isEmpty()) after = candidate
            }
        }
        val next = editing.copy(after = after)
        draft = next
        status = null
        if (RemoteCatalog.lostActions(next.before, next.after, next.screen, next.defaults).isEmpty()) saveDraft()
        else pane = GuidePane.REVIEW
    }
    fun openPicker(button: RemoteButton, press: RemotePress) {
        if (state.loading || busy || capture != null || RemoteCatalog.isProtected(screen, button)) return
        draft = RemoteEditDraft(screen, press, button, configuration, configuration, state.revision, defaults)
        status = null
        pane = GuidePane.ACTIONS
    }

    fun startCapture(purpose: GuideCapturePurpose, replacement: RemoteAction? = null) {
        if (capture != null || busy || state.loading) return
        capturePurpose = purpose
        captureAction = replacement
        captureTimedOut = false
        if (purpose == GuideCapturePurpose.FIND) { pendingFound = null; pane = GuidePane.FIND }
        if (purpose == GuideCapturePurpose.ADD) pane = GuidePane.ADD
        capture = RemoteButtonCapture(
            onCaptured = { button ->
                capture = null; capturePurpose = null; captureAction = null
                helperNote = null
                when (purpose) {
                    GuideCapturePurpose.FIND -> {
                        if (buttons.any { it.canonical() == button.canonical() }) {
                            status = context.getString(R.string.remote_buttons_found, remoteButtonName(context, button, store.state.value.configuration))
                            pane = null
                            focusTarget = cellKey(button.canonical(), RemotePress.ONCE)
                        } else {
                            pendingFound = button
                            pane = GuidePane.FIND_CONFIRM
                        }
                    }
                    GuideCapturePurpose.ADD -> {
                        val alreadyThere = buttons.any { it.canonical() == button.canonical() }
                        busy = true
                        scope.launch {
                            try {
                                val result = store.addButton(button)
                                val name = remoteButtonName(context, button, store.state.value.configuration)
                                mutationMessage(result, context.getString(
                                    if (alreadyThere) R.string.remote_guide_already_added else R.string.remote_guide_added, name))
                                if (result == RemoteMutationResult.SAVED || result == RemoteMutationResult.UNCHANGED) {
                                    pane = null
                                    focusTarget = cellKey(button.canonical(), RemotePress.ONCE)
                                }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { status = context.getString(R.string.remote_guide_save_failed) }
                            finally { busy = false }
                        }
                    }
                    GuideCapturePurpose.REPLACEMENT -> {
                        val wanted = replacement ?: return@RemoteButtonCapture
                        val editing = draft
                        if (RemoteCatalog.isProtected(editing?.screen ?: screen, button)) {
                            status = context.getString(R.string.remote_guide_replacement_protected)
                        } else if (editing != null) {
                            if (editing.button.canonical() == button.canonical()) status = context.getString(R.string.remote_guide_replacement_duplicate)
                            else {
                                val withExtra = if (button.canonical() in RemoteCatalog.standardButtons || editing.after.extras.any { it.button.canonical() == button.canonical() }) editing.after
                                    else editing.after.copy(extras = editing.after.extras + RemoteExtraButton(button))
                                draft = editing.copy(after = withExtra.confirmButton(button).withBinding(editing.screen, RemotePress.ONCE, button, wanted))
                                status = context.getString(R.string.remote_guide_replacement_added, remoteButtonName(context, button, withExtra), context.getString(wanted.titleRes(editing.screen)))
                            }
                        } else {
                            val current = store.state.value
                            val withExtra = if (button.canonical() in RemoteCatalog.standardButtons || current.configuration.extras.any { it.button.canonical() == button.canonical() }) current.configuration
                                else current.configuration.copy(extras = current.configuration.extras + RemoteExtraButton(button))
                            draft = RemoteEditDraft(screen, RemotePress.ONCE, button, current.configuration,
                                withExtra.confirmButton(button).withBinding(screen, RemotePress.ONCE, button, wanted), current.revision, defaults)
                            pane = GuidePane.REVIEW
                        }
                    }
                }
            },
            onCancelled = {
                capture = null; capturePurpose = null; captureAction = null
                if (purpose == GuideCapturePurpose.FIND || purpose == GuideCapturePurpose.ADD) {
                    pane = null; helperNote = null
                    focusTarget = if (purpose == GuideCapturePurpose.FIND) "find" else "add"
                }
            },
            onIssue = { issue ->
                captureTimedOut = false
                status = context.getString(if (issue == RemoteCaptureIssue.AMBIGUOUS) R.string.remote_guide_capture_ambiguous else R.string.remote_guide_capture_unsupported)
            },
            drainTo = router
        )
    }
    fun handleKey(event: KeyEvent): Boolean =
        router?.consumeDrained(event.nativeKeyEvent) == true || capture?.dispatch(event.nativeKeyEvent) == true

    fun openHelper(fromPrompt: Boolean) {
        helperFromPrompt = fromPrompt
        helperNote = null
        pane = GuidePane.APP_HELPER
    }
    fun goToAndroidSettings() {
        // Coming back with the helper on carries on where the user was: listening for that button.
        waitingForHelper = if (helperFromPrompt) promptPurpose ?: GuideCapturePurpose.ADD else null
        wentToHelperSettings = true
        if (!AppButtons.openAccessibilitySettings(context)) {
            waitingForHelper = null
            wentToHelperSettings = false
            helperNote = context.getString(R.string.app_buttons_no_settings)
        }
    }

    // Arrows, OK and Back keep working normally in this screen: changed buttons only apply elsewhere.
    DisposableEffect(router) {
        val suspension = router?.suspendRemapping()
        onDispose { suspension?.close() }
    }
    DisposableEffect(capture, router) {
        val owned = capture
        // With the helper on, app buttons come straight here while we listen.
        if (owned != null) AppButtons.listener = { event -> owned.dispatch(event) }
        onDispose {
            if (owned != null && AppButtons.listener != null) AppButtons.listener = null
            owned?.close(router)
        }
    }
    DisposableEffect(lifecycle, capture) {
        val owned = capture
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (owned != null) {
                    // Something took Nuvio off screen while it was listening: most likely an app
                    // button that Android handles before apps see it.
                    val purpose = capturePurpose
                    if (purpose == GuideCapturePurpose.ADD || purpose == GuideCapturePurpose.FIND) escapedPurpose = purpose
                    owned.cancel()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun handleResume() {
        val waiting = waitingForHelper
        val escaped = escapedPurpose
        val wentToSettings = wentToHelperSettings
        waitingForHelper = null
        escapedPurpose = null
        wentToHelperSettings = false
        when {
            waiting != null && AppButtons.isOn(context) -> {
                // Back from Android settings with the helper on: listen for the button again.
                pane = null
                startCapture(waiting)
                helperNote = context.getString(R.string.app_buttons_ready)
            }
            (waiting != null || wentToSettings) && !AppButtons.isOn(context) -> helperNote =
                if (AppButtons.needsRestrictedSettingsStep()) {
                    context.getString(R.string.app_buttons_still_off_restricted) + " " +
                        context.getString(R.string.app_buttons_adb_hint, context.packageName)
                } else context.getString(R.string.app_buttons_still_off)
            escaped != null && helperAvailable && !AppButtons.isOn(context) -> {
                promptPurpose = escaped
                openHelper(fromPrompt = true)
            }
            escaped != null -> status = context.getString(R.string.app_buttons_tv_keeps)
        }
    }
    val onResume by rememberUpdatedState(::handleResume)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) onResume() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(capture) { if (capture != null) { delay(12_000); captureTimedOut = true } }
    LaunchedEffect(focusTarget, pane, capture, buttons.map { it.identity }) {
        val target = focusTarget ?: return@LaunchedEffect
        if (pane != null || capture != null) return@LaunchedEffect
        val requester = when (target) {
            "find" -> findFocus
            "add" -> addFocus
            "helper" -> helperFocus
            "check" -> checkFocus
            "reset" -> resetFocus
            else -> cellRequester(target)
        }
        val row = buttons.indexOfFirst { target.startsWith(it.identity + "|") }
        repeat(12) {
            when {
                row >= 0 -> listState.scrollToItem(FIRST_BUTTON_ROW + row)
                target == "find" || target == "add" -> listState.scrollToItem(1)
            }
            withFrameNanos { }
            if (runCatching { requester.requestFocus(FocusDirection.Enter) }.getOrDefault(false)) {
                focusTarget = null
                return@LaunchedEffect
            }
            delay(60)
        }
        // A button that can't be changed here has nothing to highlight; stay near Find.
        runCatching { findFocus.requestFocus() }
        focusTarget = null
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(
            title = stringResource(R.string.remote_buttons_title),
            subtitle = stringResource(R.string.remote_buttons_subtitle)
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("remote_buttons"),
            state = listState,
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            item(key = "screens") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RemoteScreen.entries.forEach { item ->
                        RemoteScreenTab(
                            label = stringResource(item.titleRes()),
                            selected = item == screen,
                            onSelect = { if (screen != item) { screen = item; status = null } },
                            modifier = Modifier.weight(1f)
                                .then(if (item == screen) Modifier.focusRequester(firstFocus) else Modifier)
                                .testTag("remote_screen_${item.name}")
                        )
                    }
                }
            }
            item(key = "tools") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GuideRow(stringResource(R.string.remote_guide_find_button), { startCapture(GuideCapturePurpose.FIND) },
                        Modifier.weight(1f).focusRequester(findFocus).testTag("remote_find_button"),
                        enabled = !state.loading && !busy && capture == null, leadingIcon = Icons.Default.Search)
                    GuideRow(stringResource(R.string.remote_buttons_add_title), { startCapture(GuideCapturePurpose.ADD) },
                        Modifier.weight(1f).focusRequester(addFocus).testTag("remote_add_button"),
                        enabled = !state.loading && !busy && capture == null, leadingIcon = Icons.Default.Add)
                }
            }
            item(key = "status") {
                val message = visibleError ?: status ?: if (state.loading) stringResource(R.string.remote_guide_wait) else null
                if (message != null || state.canUndo) Row(
                    Modifier.fillMaxWidth().background(NuvioTheme.colors.BackgroundCard, NuvioTheme.shapes.badge)
                        .padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(message ?: stringResource(R.string.remote_guide_saved), Modifier.weight(1f).testTag("remote_status"),
                        color = if (visibleError == null) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium)
                    if (state.canUndo) GuideRow(stringResource(R.string.remote_guide_undo), {
                        perform(context.getString(R.string.remote_guide_undone)) { store.undo() }
                    }, Modifier.widthIn(max = 230.dp).testTag("remote_undo"), enabled = !busy && capture == null,
                        style = GuideRowStyle.QUIET, leadingIcon = Icons.Default.Undo)
                }
            }
            item(key = "columns") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ColumnLabel(stringResource(R.string.remote_buttons_column_button), Modifier.weight(0.3f))
                    ColumnLabel(stringResource(R.string.remote_press_once), Modifier.weight(0.35f))
                    ColumnLabel(stringResource(R.string.remote_press_hold), Modifier.weight(0.35f))
                }
            }
            items(buttons, key = { it.identity }) { button ->
                val fixed = RemoteCatalog.isProtected(screen, button)
                val extra = extras.firstOrNull { it.button.canonical() == button.canonical() }
                ButtonRow(
                    name = remoteButtonName(context, button, configuration),
                    detail = extra?.label?.takeIf { it.isNotBlank() }?.let {
                        context.getString(R.string.remote_guide_physical_button, remotePhysicalButtonName(context, button, configuration))
                    }
                ) {
                    RemotePress.entries.forEach { press ->
                        val changed = configuration.bindings.any { it.screen == screen && it.press == press && it.button.canonical() == button.canonical() }
                        val action = RemoteCatalog.effectiveAction(configuration, screen, press, button, defaults)
                        PressCell(
                            text = actionTitle(action, screen, press, button),
                            changed = changed,
                            fixed = fixed,
                            onClick = { openPicker(button, press) },
                            modifier = Modifier.weight(0.35f).focusRequester(cellRequester(cellKey(button, press)))
                                .testTag("remote_cell_${button.keyCode}_${press.name}")
                        )
                    }
                }
            }
            item(key = "more") {
                SettingsGroupCard(title = stringResource(R.string.remote_buttons_more)) {
                    if (helperAvailable) SettingsActionRow(
                        title = stringResource(R.string.app_buttons_row_title),
                        subtitle = stringResource(R.string.app_buttons_row_subtitle),
                        value = stringResource(if (helperRunning || AppButtons.isOn(context)) R.string.remote_value_on else R.string.remote_value_off),
                        leadingIcon = Icons.Default.SettingsRemote,
                        onClick = { openHelper(fromPrompt = false) },
                        modifier = Modifier.focusRequester(helperFocus).testTag("remote_app_buttons")
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.remote_guide_check_buttons),
                        subtitle = null,
                        leadingIcon = Icons.Default.Rule,
                        onClick = { pane = GuidePane.CHECK },
                        enabled = capture == null,
                        modifier = Modifier.focusRequester(checkFocus).testTag("remote_check")
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.remote_guide_reset),
                        subtitle = stringResource(R.string.remote_guide_reset_message),
                        leadingIcon = Icons.Default.Restore,
                        onClick = { pane = GuidePane.RESET },
                        enabled = capture == null && !state.loading,
                        modifier = Modifier.focusRequester(resetFocus).testTag("remote_reset")
                    )
                }
            }
        }
    }

    when (pane) {
        GuidePane.ADD -> GuideSheet(stringResource(R.string.remote_buttons_add_title), ::closePane, ::handleKey,
            footer = { GuideRow(stringResource(R.string.remote_guide_cancel), ::closePane,
                Modifier.testTag("remote_add_cancel"), style = GuideRowStyle.QUIET) }) {
            ListeningReadout(stringResource(R.string.remote_guide_add_prompt),
                helperNote ?: stringResource(if (captureTimedOut) R.string.remote_guide_add_still_listening else R.string.remote_guide_add_hint))
            if (status != null && capture != null) GuideText(status!!, secondary = true)
        }
        GuidePane.FIND -> GuideSheet(stringResource(R.string.remote_guide_find_button), ::closePane, ::handleKey,
            footer = { GuideRow(stringResource(R.string.remote_guide_cancel), ::closePane,
                Modifier.testTag("remote_find_cancel"), style = GuideRowStyle.QUIET) }) {
            ListeningReadout(stringResource(R.string.remote_guide_find_prompt),
                helperNote ?: stringResource(if (captureTimedOut) R.string.remote_guide_find_waiting else R.string.remote_guide_find_safe))
        }
        GuidePane.APP_HELPER -> AppButtonsHelperSheet(
            fromPrompt = helperFromPrompt,
            on = helperRunning || AppButtons.isOn(context),
            note = helperNote,
            onOpenSettings = ::goToAndroidSettings,
            onOpenAppInfo = { AppButtons.openAppInfo(context) },
            onDismiss = ::closePane,
            onKey = ::handleKey
        )
        else -> RemoteGuideOverlays(
            pane = pane, screen = draft?.screen ?: screen, press = draft?.press ?: RemotePress.ONCE,
            selected = renameTarget ?: draft?.button ?: buttons.first(),
            configuration = configuration, defaults = draft?.defaults ?: defaults, draft = draft, busy = busy,
            captureAction = captureAction, captureTimedOut = captureTimedOut, status = visibleError ?: status,
            onKey = ::handleKey, onDismiss = ::closePane,
            onScreen = { screen = it; pane = null },
            onAction = ::chooseAction,
            onButton = { button, kind -> pane = null; draft = null; focusTarget = cellKey(button.canonical(), kind) },
            onReplacement = { startCapture(GuideCapturePurpose.REPLACEMENT, it) },
            onCancelCapture = { capture?.cancel() },
            onSave = ::saveDraft,
            onReset = {
                perform(context.getString(R.string.remote_guide_reset_done)) {
                    store.reset().also { if (it == RemoteMutationResult.SAVED || it == RemoteMutationResult.UNCHANGED) { pane = null; focusTarget = "reset" } }
                }
            },
            onRename = { label ->
                val target = renameTarget ?: return@RemoteGuideOverlays
                perform(context.getString(R.string.remote_guide_saved)) {
                    store.renameButton(target, label).also {
                        if (it == RemoteMutationResult.SAVED || it == RemoteMutationResult.UNCHANGED) {
                            focusTarget = cellKey(target.canonical(), RemotePress.ONCE)
                            renameTarget = null; pane = null
                        }
                    }
                }
            },
            foundButton = pendingFound,
            onAddFound = {
                val found = pendingFound
                if (found != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            val result = store.addButton(found)
                            mutationMessage(result, context.getString(R.string.remote_guide_added,
                                remoteButtonName(context, found, store.state.value.configuration)))
                            if (result == RemoteMutationResult.SAVED || result == RemoteMutationResult.UNCHANGED) {
                                pendingFound = null; pane = null
                                focusTarget = cellKey(found.canonical(), RemotePress.ONCE)
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { status = context.getString(R.string.remote_guide_save_failed) }
                        finally { busy = false }
                    }
                }
            },
            allScreens = allScreens,
            onToggleAllScreens = { allScreens = !allScreens },
            onRenameButton = draft?.button?.takeIf { button ->
                button.canonical() !in RemoteCatalog.standardButtons &&
                    configuration.extras.any { it.button.canonical() == button.canonical() }
            }?.let { button -> { renameTarget = button; draft = null; pane = GuidePane.RENAME } }
        )
    }
}

@Composable
private fun ColumnLabel(text: String, modifier: Modifier) {
    Text(text.uppercase(), modifier, color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.labelMedium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ListeningReadout(prompt: String, hint: String) {
    GuideReadout(prompt, hint, Modifier.testTag("remote_listening"), emphasized = true)
}

@Composable
private fun RemoteScreenTab(label: String, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val shape = settingsRowShape()
    Card(
        onClick = onSelect,
        modifier = modifier.onFocusChanged { if (it.isFocused) onSelect() },
        colors = CardDefaults.colors(
            containerColor = if (selected) NuvioTheme.colors.SurfaceVariant else NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        shape = CardDefaults.shape(shape),
        border = CardDefaults.border(
            border = if (selected) Border(BorderStroke(1.dp, NuvioTheme.colors.Secondary), shape = shape) else Border.None,
            focusedBorder = Border(NuvioTheme.focusRing.border(2.dp), shape = shape)
        ),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ButtonRow(name: String, detail: String?, cells: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(NuvioTheme.colors.BackgroundCard, settingsRowShape())
            .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(0.3f)) {
            Text(name, color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        cells()
    }
}

@Composable
private fun PressCell(text: String, changed: Boolean, fixed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = settingsRowShape()
    if (fixed) {
        Row(modifier.heightIn(min = 46.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, Modifier.weight(1f, fill = false), color = NuvioTheme.colors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Tag(stringResource(R.string.remote_buttons_fixed))
        }
        return
    }
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        shape = CardDefaults.shape(shape),
        border = CardDefaults.border(
            border = Border.None,
            focusedBorder = Border(NuvioTheme.focusRing.border(2.dp), shape = shape)
        ),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, Modifier.weight(1f, fill = false), color = NuvioTheme.colors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (changed) Tag(stringResource(R.string.remote_buttons_changed), strong = true)
        }
    }
}

@Composable
private fun Tag(text: String, strong: Boolean = false) {
    Text(text,
        Modifier.background(if (strong) NuvioTheme.colors.Secondary.copy(alpha = .18f) else NuvioTheme.colors.Secondary.copy(alpha = .08f), NuvioTheme.shapes.badge)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = if (strong) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
        style = MaterialTheme.typography.labelSmall, maxLines = 1)
}

@Composable
private fun AppButtonsHelperSheet(
    fromPrompt: Boolean,
    on: Boolean,
    note: String?,
    onOpenSettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onDismiss: () -> Unit,
    onKey: (KeyEvent) -> Boolean
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(70); runCatching { first.requestFocus() } }
    GuideSheet(
        stringResource(if (fromPrompt) R.string.app_buttons_prompt_title else R.string.app_buttons_manage_title),
        onDismiss, onKey, width = 640.dp,
        footer = {
            GuideRow(stringResource(R.string.app_buttons_open_settings), onOpenSettings,
                Modifier.focusRequester(first).testTag("app_buttons_open_settings"), style = GuideRowStyle.PRIMARY)
            if (!on && AppButtons.needsRestrictedSettingsStep()) GuideRow(stringResource(R.string.app_buttons_open_app_info), onOpenAppInfo,
                Modifier.testTag("app_buttons_app_info"))
            GuideRow(stringResource(if (fromPrompt) R.string.app_buttons_not_now else R.string.remote_guide_done), onDismiss,
                style = GuideRowStyle.QUIET)
        }
    ) {
        GuideText(stringResource(if (fromPrompt) R.string.app_buttons_prompt_message else R.string.app_buttons_manage_message))
        GuideText(stringResource(if (on) R.string.app_buttons_status_on else R.string.app_buttons_status_off), secondary = true)
        if (on) GuideText(stringResource(R.string.app_buttons_turn_off), secondary = true)
        else {
            GuideText(stringResource(R.string.app_buttons_step_1))
            GuideText(stringResource(R.string.app_buttons_step_2))
            GuideText(stringResource(R.string.app_buttons_step_3))
            if (AppButtons.needsRestrictedSettingsStep()) {
                GuideText(stringResource(R.string.app_buttons_restricted_hint), secondary = true)
                GuideText(stringResource(R.string.app_buttons_adb_hint, LocalContext.current.packageName), secondary = true)
            }
        }
        GuideText(stringResource(R.string.app_buttons_privacy), secondary = true)
        if (note != null) GuideReadout(stringResource(R.string.app_buttons_manage_title), note)
    }
}

internal fun Context.remoteActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

/** The button's own name when the user renamed it. */
internal fun remotePhysicalButtonName(context: Context, button: RemoteButton, configuration: RemoteConfiguration): String =
    remoteButtonName(context, button, configuration.copy(extras = configuration.extras.map {
        if (it.button.canonical() == button.canonical()) it.copy(label = "") else it
    }))
