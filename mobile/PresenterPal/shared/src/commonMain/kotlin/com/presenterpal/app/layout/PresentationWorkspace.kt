package com.presenterpal.app.layout

import com.presenterpal.app.ui.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import com.presenterpal.app.events.BindVolumeButtons
import com.presenterpal.app.events.VolumeButtonSource
import com.presenterpal.app.widgets.core.LocalSlideControls
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.laser.LocalOpenPointerHelp
import com.presenterpal.app.widgets.laser.PointerHelpDialog
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.LocalPresentationInteraction
import com.presenterpal.app.widgets.laser.LocalPointerSession
import com.presenterpal.app.widgets.laser.PointerSession
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.ui.PanelShape
import com.presenterpal.app.ui.PanelGap
import com.presenterpal.app.ui.PresenterAccent
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.ui.PresenterPanel
import com.presenterpal.app.widgets.core.LocalPenControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.allWidgets
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop

private val MutedInk: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val DialogSurface: Color @Composable get() = MaterialTheme.colorScheme.surface
private val RemoveRed: Color @Composable get() = MaterialTheme.colorScheme.errorContainer
private val DestructiveInk: Color @Composable get() = MaterialTheme.colorScheme.error

/** The paired phone's layout picker and presentation surface share the live connection header. */
@Composable
fun PresentationWorkspace(
    onEndSession: () -> Unit,
    canEndSession: Boolean,
    status: @Composable () -> Unit,
    volumeButtons: VolumeButtonSource,
    presenting: Boolean,
    interactionBlocked: Boolean = false,
    widgets: List<PresenterWidget> = allWidgets,
) {
    val feedback = LocalPresenterFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val settings = LocalSettings.current
    // Wait for saved settings so the layout picker does not flash before the saved workspace opens.
    if (!settings.loaded) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { status() }
            }
            Box(Modifier.weight(1f))
        }
        return
    }
    val state = rememberSaveable(
        settings,
        saver = PresentationLayoutState.saver(
            onSelectLayout = settings::selectLayout,
            onAssignSlot = settings::assignSlot,
            onClearLayout = settings::clearLayout,
        ),
    ) {
        PresentationLayoutState(
            initial = settings.current.layout,
            onSelectLayout = settings::selectLayout,
            onAssignSlot = settings::assignSlot,
            onClearLayout = settings::clearLayout,
        )
    }
    var clearConfirmation by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var editingLayout by rememberSaveable { mutableStateOf(false) }
    var editingSlot by remember { mutableStateOf<Int?>(null) }
    val layout = state.selectedLayout
    val assignments = layout?.let(state::widgetsFor).orEmpty()

    val picker = remember { MutableTransitionState(state.choosingLayout) }
    picker.targetState = state.choosingLayout
    val workspaceAlpha by animateFloatAsState(if (state.choosingLayout) 0f else 1f, tween(180), label = "Workspace visibility")
    var pointerHelpSize by remember { mutableStateOf<WidgetSize?>(null) }
    val controlsActive = pointerHelpSize == null && layout != null && !editingLayout && !picker.currentState && !picker.targetState &&
        editingSlot == null && !menuOpen && !clearConfirmation && !interactionBlocked
    // Keep acknowledgement through reconnects; reset it for the next slideshow.
    var volumeTipAcknowledged by rememberSaveable(presenting) { mutableStateOf(false) }
    val showVolumeTip = presenting && !volumeTipAcknowledged &&
        !settings.current.hideVolumeNavigationTip && controlsActive
    val slides = LocalSlideControls.current
    val pointer = LocalPointerControls.current
    val pen = LocalPenControls.current
    val session = remember { PointerSession() }
    val gatedSlides = slides.copy(enabled = slides.enabled && controlsActive && !showVolumeTip)
    if (presenting) BindVolumeButtons(volumeButtons, gatedSlides)
    PresenterBackHandler(editingLayout || (state.choosingLayout && layout != null)) {
        feedback.haptic()
        if (editingLayout) editingLayout = false else state.closePicker()
    }
    CompositionLocalProvider(LocalOpenPointerHelp provides { pointerHelpSize = it },
        LocalSlideControls provides gatedSlides,
        LocalPointerControls provides pointer.copy(enabled = pointer.enabled && controlsActive && !showVolumeTip,
            unavailableReason = if (!controlsActive) "Controls paused while editing" else pointer.unavailableReason),
        LocalPenControls provides if (controlsActive && !showVolumeTip) pen else pen.copy(target = null),
        LocalPresentationInteraction provides (controlsActive && !showVolumeTip), LocalPointerSession provides session) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { status() }
                if (editingLayout && !state.choosingLayout) {
                    PresenterTextButton(onClick = { editingLayout = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Done", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)
                    }
                } else Box {
                    PresenterIconButton(onClick = { menuOpen = true }) { Icon(Lucide.EllipsisVertical, "Layout and session options", tint = PresenterInk) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                        containerColor = DialogSurface, shape = PanelShape) {
                        if (!state.choosingLayout && layout != null) {
                            DropdownMenuItem(text = { Text("Edit layout", color = PresenterInk) },
                                leadingIcon = { Icon(Lucide.Pencil, null, tint = MutedInk) },
                                onClick = { feedback.haptic(); menuOpen = false; editingLayout = true })
                            DropdownMenuItem(text = { Text("Change layout", color = PresenterInk) },
                                leadingIcon = { Icon(Lucide.PanelsTopLeft, null, tint = MutedInk) },
                                onClick = { feedback.haptic(); menuOpen = false; state.showPicker() })
                            val canClear = assignments.any { it != null }
                            DropdownMenuItem(text = { Text("Clear layout", color = if (canClear) DestructiveInk else MutedInk.copy(alpha = .4f)) },
                                leadingIcon = { Icon(Lucide.Trash2, null, tint = if (canClear) DestructiveInk else MutedInk.copy(alpha = .4f)) },
                                enabled = canClear, onClick = { feedback.haptic(); menuOpen = false; clearConfirmation = true })
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        DropdownMenuItem(text = { Text("Show volume button tip again", color = PresenterInk) },
                            leadingIcon = { Icon(Lucide.Lightbulb, null, tint = MutedInk) },
                            onClick = {
                                menuOpen = false
                                settings.setVolumeNavigationTipHidden(false)
                                feedback.show("Volume button tip will show again", ToastKind.Success, cue = HapticCue.Success)
                            })
                        DropdownMenuItem(text = { Text("End session", color = if (canEndSession) PresenterInk else MutedInk) },
                            leadingIcon = { Icon(Lucide.LogOut, null, tint = MutedInk) }, enabled = canEndSession,
                            onClick = { feedback.haptic(HapticCue.Warning); menuOpen = false; onEndSession() })
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                // Keep the current widgets' local UI state alive while browsing the picker.
                // Unplaced content is also excluded from hit testing and accessibility.
                if (layout != null) Column(Modifier.fillMaxSize().graphicsLayer { alpha = workspaceAlpha }.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        if (workspaceAlpha > 0f) placeable.placeRelative(0, 0)
                    }
                }) {
                    if (editingLayout) {
                        Text("Editing · ${layout.name}",
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            color = MutedInk, style = MaterialTheme.typography.labelLarge)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().padding(start = PanelGap, end = PanelGap, bottom = PanelGap),
                        verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                        layout.slots.forEachIndexed { index, slot ->
                            val widget = widgets.find { it.id == assignments[index] && slot.widgetSize in it.supportedSizes }
                            PresenterPanel(Modifier.weight(slot.quarters.toFloat()).fillMaxWidth()) {
                                if (widget == null) {
                                    Column(Modifier.fillMaxSize().clickable(role = Role.Button,
                                        onClickLabel = "Choose widget for slot ${index + 1}", onClick = { feedback.haptic(); editingSlot = index }),
                                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Lucide.Plus, null, Modifier.size(24.dp), tint = MutedInk)
                                        Spacer(Modifier.height(4.dp))
                                        Text("Add widget", color = PresenterInk, style = MaterialTheme.typography.titleSmall)
                                    }
                                } else {
                                    Box(Modifier.fillMaxSize()) {
                                        // Keep exactly one instance, with fixed bounds, throughout edit-mode transitions.
                                        key(layout.id, index, widget.id) {
                                            val appearance = remember { Animatable(0f) }
                                            LaunchedEffect(Unit) { appearance.animateTo(1f, tween(160)) }
                                            Box(Modifier.fillMaxSize().graphicsLayer { alpha = appearance.value }) {
                                                widget.Content(slot.widgetSize, Modifier.fillMaxSize())
                                            }
                                        }
                                        androidx.compose.animation.AnimatedVisibility(editingLayout, enter = fadeIn(tween(140)), exit = fadeOut(tween(110))) {
                                            Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = .94f))
                                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                                                .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                PresenterIconButton(onClick = { state.assign(index, null) }, cue = HapticCue.Warning) {
                                                    Box(Modifier.size(28.dp).background(RemoveRed, CircleShape), contentAlignment = Alignment.Center) {
                                                        Icon(Lucide.Minus, "Remove ${widget.displayName} from slot ${index + 1}", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                                                    }
                                                }
                                                Text(widget.displayName, Modifier.weight(1f), color = PresenterInk,
                                                    style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                                PresenterIconButton(onClick = { editingSlot = index }) {
                                                    Icon(Lucide.ArrowLeftRight, "Change widget in slot ${index + 1}", tint = PresenterInk)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(picker, enter = fadeIn(tween(180)) + if (reducedMotion) EnterTransition.None else
                    slideInVertically(tween(200, easing = LinearOutSlowInEasing)) { it / 32 },
                    exit = fadeOut(tween(140))) {
                    LayoutPicker(state, Modifier.fillMaxSize())
                }
            }
        }

    } // Gated presentation controls

    pointerHelpSize?.let { size ->
        PointerHelpDialog(size, pen.target?.colorSupported != false, onDismiss = { pointerHelpSize = null })
    }

    if (showVolumeTip) VolumeNavigationTipDialog(
        onDismiss = { volumeTipAcknowledged = true },
        onConfirm = { doNotShowAgain ->
            if (doNotShowAgain) settings.setVolumeNavigationTipHidden(true)
            volumeTipAcknowledged = true
        },
    )

    if (clearConfirmation) AlertDialog(
        onDismissRequest = { clearConfirmation = false }, containerColor = DialogSurface,
        titleContentColor = PresenterInk, textContentColor = MutedInk,
        title = { Text("Clear this layout?") },
        text = { Text("Remove every widget from ${layout?.name.orEmpty()}? Other layouts will keep their widgets.") },
        confirmButton = { PresenterTextButton(onClick = { state.clearCurrent(); clearConfirmation = false }, cue = HapticCue.Warning) { Text("Clear layout", color = DestructiveInk) } },
        dismissButton = { PresenterTextButton(onClick = { clearConfirmation = false }) { Text("Cancel", color = PresenterInk) } },
    )

    editingSlot?.let { index ->
        if (layout != null) WidgetPicker(index, widgets.filter { layout.slots[index].widgetSize in it.supportedSizes },
            assignments[index], onSelect = { feedback.haptic(HapticCue.Selection); state.assign(index, it); editingSlot = null },
            onDismiss = { editingSlot = null })
    }
}

@Composable
private fun LayoutPicker(state: PresentationLayoutState, modifier: Modifier) {
    val feedback = LocalPresenterFeedback.current
    // A large middle offset permits continuous swiping in either direction, including last -> first.
    val count = presentationLayouts.size
    val start = Int.MAX_VALUE / 2 - (Int.MAX_VALUE / 2 % count)
    val pager = rememberPagerState(initialPage = start + presentationLayouts.indexOf(state.selectedLayout).coerceAtLeast(0),
        pageCount = { Int.MAX_VALUE })
    val scope = rememberCoroutineScope()
    val selected = presentationLayouts[pager.currentPage % count]
    LaunchedEffect(pager) {
        // Follow the highlighted card at the swipe midpoint, while the finger is still moving.
        snapshotFlow { pager.currentPage }.drop(1).collect { feedback.haptic(HapticCue.Selection) }
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Choose presenting view", Modifier.weight(1f), color = PresenterInk, style = MaterialTheme.typography.headlineSmall)
            if (state.selectedLayout != null) PresenterIconButton(onClick = state::closePicker) { Icon(Lucide.X, "Back to current layout", tint = PresenterInk) }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 54.dp, vertical = 16.dp), pageSpacing = 16.dp) { page ->
            val layout = presentationLayouts[page % count]
            val highlighted = page == pager.currentPage
            val selection = if (highlighted) {
                Modifier.clickable(
                    enabled = state.choosingLayout && !pager.isScrollInProgress,
                    role = Role.Button,
                    onClickLabel = "Open layout",
                    onClick = { feedback.haptic(HapticCue.Selection); state.select(layout) },
                ).semantics { contentDescription = layout.name }
            } else Modifier
            Column(Modifier.fillMaxSize().widthIn(max = 420.dp)
                .clip(PanelShape).background(MaterialTheme.colorScheme.surface)
                .border(if (highlighted) 2.dp else 1.dp, if (highlighted) PresenterAccent else MaterialTheme.colorScheme.outlineVariant, PanelShape)
                .then(selection)
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                layout.slots.forEachIndexed { index, slot ->
                    Box(Modifier.weight(slot.quarters.toFloat()).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, PanelShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, PanelShape), contentAlignment = Alignment.Center) {
                        Text("${index + 1}", Modifier.clearAndSetSemantics {},
                            color = MutedInk, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PresenterIconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = !pager.isScrollInProgress) {
                Icon(Lucide.ChevronLeft, "Previous layout", tint = PresenterInk)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(selected.name, color = PresenterInk, style = MaterialTheme.typography.titleMedium)
                Text("${pager.currentPage % count + 1} of $count · ${selected.slots.size} ${if (selected.slots.size == 1) "slot" else "slots"}",
                    color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
            PresenterIconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = !pager.isScrollInProgress) {
                Icon(Lucide.ChevronRight, "Next layout", tint = PresenterInk)
            }
        }
    }
}

@Composable
private fun WidgetPicker(slot: Int, widgets: List<PresenterWidget>, currentId: String?,
    onSelect: (PresenterWidget) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = DialogSurface,
        titleContentColor = PresenterInk, textContentColor = PresenterInk,
        title = { Text("Widget for slot ${slot + 1}") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                widgets.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
                        row.forEach { widget ->
                            WidgetChoice(widget, widget.id == currentId, Modifier.weight(1f)) { onSelect(widget) }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (widgets.isEmpty()) Text("No available widgets for this slot.", color = MutedInk)
            }
        },
        confirmButton = { PresenterTextButton(onClick = onDismiss) { Text("Cancel", color = PresenterInk) } },
    )
}

@Composable
private fun WidgetChoice(widget: PresenterWidget, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.heightIn(min = 112.dp).clip(PanelShape)
        .background(if (selected) colors.primaryContainer else colors.surfaceVariant)
        .then(if (selected) Modifier.border(1.5.dp, colors.secondary, PanelShape) else Modifier)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { this.selected = selected }, contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(44.dp).background(colors.secondaryContainer, PanelShape), contentAlignment = Alignment.Center) {
                Icon(widget.pickerIcon, null, Modifier.size(24.dp), tint = colors.secondary)
            }
            Text(widget.displayName, color = PresenterInk, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium)
        }
        if (selected) Icon(Lucide.Check, null, Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp), tint = colors.secondary)
    }
}

private val PresenterWidget.pickerIcon: ImageVector
    get() = when (id) {
        "laser-pointer" -> Lucide.Crosshair
        "speaker-notes" -> Lucide.StickyNote
        "next-slide" -> Lucide.SkipForward
        "current-slide" -> Lucide.Presentation
        "pacing-timer" -> Lucide.Timer
        else -> Lucide.LayoutGrid
    }

@Composable
private fun VolumeNavigationTipDialog(onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    var doNotShowAgain by rememberSaveable { mutableStateOf(false) }
    val feedback = LocalPresenterFeedback.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = PanelShape,
        containerColor = DialogSurface,
        titleContentColor = PresenterInk,
        textContentColor = MutedInk,
        title = { Text("Navigate with volume buttons") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("While presenting, use your phone’s volume buttons to move between slides in any layout.")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Volume up: next slide")
                    Text("Volume down: previous slide")
                }
                Row(
                    Modifier.fillMaxWidth().clip(PanelShape)
                        .toggleable(value = doNotShowAgain, role = Role.Checkbox, onValueChange = {
                            feedback.haptic(HapticCue.Selection)
                            doNotShowAgain = it
                        }).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = doNotShowAgain, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text("Do not show again", color = PresenterInk)
                }
            }
        },
        confirmButton = { PresenterTextButton(onClick = { onConfirm(doNotShowAgain) }) { Text("OK") } },
    )
}
