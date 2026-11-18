package com.presenterpal.app.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.ui.AccentGreen
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.ui.GlassPanel
import com.presenterpal.app.widgets.core.LocalPenControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.allWidgets
import kotlinx.coroutines.launch

private val MutedInk = Color(0xFFA8ADB3)
private val DialogSurface = Color(0xFF202124)
private val RemoveRed = Color(0xFFD93F46)
private val DestructiveInk = Color(0xFFFF8A80)

/** The paired phone's layout picker and presentation surface share the live connection header. */
@Composable
fun PresentationWorkspace(
    onEndSession: () -> Unit,
    canEndSession: Boolean,
    status: @Composable () -> Unit,
    widgets: List<PresenterWidget> = allWidgets,
) {
    val settings = LocalSettings.current
    // Wait for the off-thread settings load so an existing layout skips LayoutPicker without flashing.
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

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { status() }
            if (editingLayout && !state.choosingLayout) {
                TextButton(onClick = { editingLayout = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Done", color = AccentGreen, style = MaterialTheme.typography.titleSmall)
                }
            } else Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Lucide.EllipsisVertical, "Layout and session options", tint = GlassInk) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                    containerColor = DialogSurface, shape = RoundedCornerShape(16.dp)) {
                    if (!state.choosingLayout && layout != null) {
                        DropdownMenuItem(text = { Text("Edit layout", color = GlassInk) },
                            leadingIcon = { Icon(Lucide.Pencil, null, tint = MutedInk) },
                            onClick = { menuOpen = false; editingLayout = true })
                        DropdownMenuItem(text = { Text("Change layout", color = GlassInk) },
                            leadingIcon = { Icon(Lucide.PanelsTopLeft, null, tint = MutedInk) },
                            onClick = { menuOpen = false; state.showPicker() })
                        val canClear = assignments.any { it != null }
                        DropdownMenuItem(text = { Text("Clear layout", color = if (canClear) DestructiveInk else MutedInk.copy(alpha = .4f)) },
                            leadingIcon = { Icon(Lucide.Trash2, null, tint = if (canClear) DestructiveInk else MutedInk.copy(alpha = .4f)) },
                            enabled = canClear, onClick = { menuOpen = false; clearConfirmation = true })
                        HorizontalDivider(color = Color.White.copy(alpha = .1f))
                    }
                    DropdownMenuItem(text = { Text("End session", color = if (canEndSession) GlassInk else MutedInk) },
                        leadingIcon = { Icon(Lucide.LogOut, null, tint = MutedInk) }, enabled = canEndSession,
                        onClick = { menuOpen = false; onEndSession() })
                }
            }
        }
        Box(Modifier.weight(1f)) {
            // Keep the current widgets' local UI state alive while browsing the picker.
            // Unplaced content is also excluded from hit testing and accessibility.
            if (layout != null) Column(Modifier.fillMaxSize().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    if (!state.choosingLayout) placeable.placeRelative(0, 0)
                }
            }) {
                if (editingLayout) {
                    Text("Editing · ${layout.name}",
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        color = MutedInk, style = MaterialTheme.typography.labelLarge)
                }
                Column(Modifier.weight(1f).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    layout.slots.forEachIndexed { index, slot ->
                        val widget = widgets.find { it.id == assignments[index] && slot.widgetSize in it.supportedSizes }
                        GlassPanel(Modifier.weight(slot.quarters.toFloat()).fillMaxWidth()) {
                            if (widget == null) {
                                Column(Modifier.fillMaxSize().clickable(role = Role.Button,
                                    onClickLabel = "Choose widget for slot ${index + 1}", onClick = { editingSlot = index }),
                                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Lucide.Plus, null, Modifier.size(24.dp), tint = MutedInk)
                                    Spacer(Modifier.height(4.dp))
                                    Text("Add widget", color = GlassInk, style = MaterialTheme.typography.titleSmall)
                                    Text("Slot ${index + 1}", color = MutedInk, style = MaterialTheme.typography.labelSmall)
                                }
                            } else {
                                Column(Modifier.fillMaxSize()) {
                                    if (editingLayout) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { state.assign(index, null) }) {
                                                Box(Modifier.size(28.dp).background(RemoveRed, CircleShape), contentAlignment = Alignment.Center) {
                                                    Icon(Lucide.Minus, "Remove ${widget.displayName} from slot ${index + 1}", Modifier.size(18.dp), tint = Color.White)
                                                }
                                            }
                                            Text(widget.displayName, Modifier.weight(1f), color = GlassInk,
                                                style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                            IconButton(onClick = { editingSlot = index }) {
                                                Box(Modifier.size(32.dp).background(Color.White.copy(alpha = .1f), CircleShape), contentAlignment = Alignment.Center) {
                                                    Icon(Lucide.ArrowLeftRight, "Change widget in slot ${index + 1}", Modifier.size(18.dp), tint = GlassInk)
                                                }
                                            }
                                        }
                                    }
                                    // Identity changes dispose the old widget's local UI state.
                                    key(layout.id, index, widget.id) {
                                        val pen = LocalPenControls.current
                                        CompositionLocalProvider(LocalPenControls provides
                                            if (editingLayout || state.choosingLayout) pen.copy(target = null) else pen) {
                                            widget.Content(slot.widgetSize, Modifier.weight(1f).fillMaxWidth())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (state.choosingLayout) LayoutPicker(state, Modifier.fillMaxSize())
        }
    }

    if (clearConfirmation) AlertDialog(
        onDismissRequest = { clearConfirmation = false }, containerColor = DialogSurface,
        titleContentColor = GlassInk, textContentColor = MutedInk,
        title = { Text("Clear this layout?") },
        text = { Text("Remove every widget from ${layout?.name.orEmpty()}? Other layouts will keep their widgets.") },
        confirmButton = { TextButton(onClick = { state.clearCurrent(); clearConfirmation = false }) { Text("Clear layout", color = DestructiveInk) } },
        dismissButton = { TextButton(onClick = { clearConfirmation = false }) { Text("Cancel", color = GlassInk) } },
    )

    editingSlot?.let { index ->
        if (layout != null) WidgetPicker(index, state.availableWidgets(index, widgets),
            assignments[index], onSelect = { state.assign(index, it); editingSlot = null },
            onDismiss = { editingSlot = null })
    }
}

@Composable
private fun LayoutPicker(state: PresentationLayoutState, modifier: Modifier) {
    // A large middle offset permits continuous swiping in either direction, including last -> first.
    val count = presentationLayouts.size
    val start = Int.MAX_VALUE / 2 - (Int.MAX_VALUE / 2 % count)
    val pager = rememberPagerState(initialPage = start + presentationLayouts.indexOf(state.selectedLayout).coerceAtLeast(0),
        pageCount = { Int.MAX_VALUE })
    val scope = rememberCoroutineScope()
    val selected = presentationLayouts[pager.currentPage % count]
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Choose presenting view", Modifier.weight(1f), color = GlassInk, style = MaterialTheme.typography.headlineSmall)
            if (state.selectedLayout != null) IconButton(onClick = state::closePicker) { Icon(Lucide.X, "Back to current layout", tint = GlassInk) }
        }
        Text("Pick a layout. Then add your widgets.", Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            color = MutedInk, style = MaterialTheme.typography.bodyMedium)
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 54.dp, vertical = 16.dp), pageSpacing = 16.dp) { page ->
            val layout = presentationLayouts[page % count]
            val highlighted = page == pager.currentPage
            Column(Modifier.fillMaxSize().widthIn(max = 420.dp)
                .clip(RoundedCornerShape(24.dp)).background(Color(0xFF141618))
                .border(if (highlighted) 2.dp else 1.dp, if (highlighted) AccentGreen else Color(0xFF36393D), RoundedCornerShape(24.dp))
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                layout.slots.forEachIndexed { index, slot ->
                    Box(Modifier.weight(slot.quarters.toFloat()).fillMaxWidth()
                        .background(Color(0xFF25292C), RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFF41464A), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text("${index + 1}", color = MutedInk, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = !pager.isScrollInProgress) {
                Icon(Lucide.ChevronLeft, "Previous layout", tint = GlassInk)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(selected.name, color = GlassInk, style = MaterialTheme.typography.titleMedium)
                Text("${pager.currentPage % count + 1} of $count · ${selected.slots.size} ${if (selected.slots.size == 1) "slot" else "slots"}",
                    color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = !pager.isScrollInProgress) {
                Icon(Lucide.ChevronRight, "Next layout", tint = GlassInk)
            }
        }
        Button(onClick = { state.select(selected) }, enabled = !pager.isScrollInProgress,
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black)) {
            Text("Use this layout", style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun WidgetCard(widget: PresenterWidget, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.clip(shape).background(Color.White.copy(alpha = .06f))
        .then(if (selected) Modifier.border(1.5.dp, AccentGreen, shape) else Modifier)
        .clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(widget.accent.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                Icon(widget.icon, null, Modifier.size(24.dp), tint = widget.accent)
            }
            Text(widget.displayName, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
        if (selected) Icon(Lucide.Check, "Selected", Modifier.align(Alignment.TopEnd).padding(7.dp).size(15.dp), tint = AccentGreen)
    }
}

@Composable
private fun WidgetPicker(slot: Int, widgets: List<PresenterWidget>, currentId: String?,
    onSelect: (PresenterWidget) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = DialogSurface,
        titleContentColor = GlassInk, textContentColor = GlassInk,
        title = { Text("Widget for slot ${slot + 1}") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Rows of two: a lazy grid cannot sit inside this scrolling column.
                widgets.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { widget -> WidgetCard(widget, widget.id == currentId, Modifier.weight(1f)) { onSelect(widget) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (widgets.isEmpty()) Text("No available widgets for this slot.", color = MutedInk)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = GlassInk) } },
    )
}
