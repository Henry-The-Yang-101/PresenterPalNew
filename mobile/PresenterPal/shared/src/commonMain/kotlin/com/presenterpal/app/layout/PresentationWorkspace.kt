package com.presenterpal.app.layout

import com.presenterpal.app.ui.PresenterTextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.presenterpal.app.ui.PanelShape
import com.presenterpal.app.ui.PanelGap
import com.presenterpal.app.ui.PresenterAccent
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.ui.PresenterPanel
import com.presenterpal.app.widgets.core.LocalPenControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.allWidgets
import kotlinx.coroutines.launch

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
    widgets: List<PresenterWidget> = allWidgets,
) {
    val state = rememberSaveable(saver = PresentationLayoutState.Saver) { PresentationLayoutState() }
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
                PresenterTextButton(onClick = { editingLayout = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Done", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)
                }
            } else Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Lucide.EllipsisVertical, "Layout and session options", tint = PresenterInk) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                    containerColor = DialogSurface, shape = PanelShape) {
                    if (!state.choosingLayout && layout != null) {
                        DropdownMenuItem(text = { Text("Edit layout", color = PresenterInk) },
                            leadingIcon = { Icon(Lucide.Pencil, null, tint = MutedInk) },
                            onClick = { menuOpen = false; editingLayout = true })
                        DropdownMenuItem(text = { Text("Change layout", color = PresenterInk) },
                            leadingIcon = { Icon(Lucide.PanelsTopLeft, null, tint = MutedInk) },
                            onClick = { menuOpen = false; state.showPicker() })
                        val canClear = assignments.any { it != null }
                        DropdownMenuItem(text = { Text("Clear layout", color = if (canClear) DestructiveInk else MutedInk.copy(alpha = .4f)) },
                            leadingIcon = { Icon(Lucide.Trash2, null, tint = if (canClear) DestructiveInk else MutedInk.copy(alpha = .4f)) },
                            enabled = canClear, onClick = { menuOpen = false; clearConfirmation = true })
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    DropdownMenuItem(text = { Text("End session", color = if (canEndSession) PresenterInk else MutedInk) },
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
                Text(if (editingLayout) "Editing · ${layout.name}" else layout.name,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    color = MutedInk, style = MaterialTheme.typography.labelLarge)
                Column(Modifier.weight(1f).fillMaxWidth().padding(start = PanelGap, end = PanelGap, bottom = PanelGap),
                    verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                    layout.slots.forEachIndexed { index, slot ->
                        val widget = widgets.find { it.id == assignments[index] && slot.widgetSize in it.supportedSizes }
                        PresenterPanel(Modifier.weight(slot.quarters.toFloat()).fillMaxWidth()) {
                            if (widget == null) {
                                Column(Modifier.fillMaxSize().clickable(role = Role.Button,
                                    onClickLabel = "Choose widget for slot ${index + 1}", onClick = { editingSlot = index }),
                                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Lucide.Plus, null, Modifier.size(24.dp), tint = MutedInk)
                                    Spacer(Modifier.height(4.dp))
                                    Text("Add widget", color = PresenterInk, style = MaterialTheme.typography.titleSmall)
                                }
                            } else {
                                Column(Modifier.fillMaxSize()) {
                                    if (editingLayout) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { state.assign(index, null) }) {
                                                Box(Modifier.size(28.dp).background(RemoveRed, CircleShape), contentAlignment = Alignment.Center) {
                                                    Icon(Lucide.Minus, "Remove ${widget.displayName} from slot ${index + 1}", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                                                }
                                            }
                                            Text(widget.displayName, Modifier.weight(1f), color = PresenterInk,
                                                style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                            IconButton(onClick = { editingSlot = index }) {
                                                Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                                                    Icon(Lucide.ArrowLeftRight, "Change widget in slot ${index + 1}", Modifier.size(18.dp), tint = PresenterInk)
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
        titleContentColor = PresenterInk, textContentColor = MutedInk,
        title = { Text("Clear this layout?") },
        text = { Text("Remove every widget from ${layout?.name.orEmpty()}? Other layouts will keep their widgets.") },
        confirmButton = { PresenterTextButton(onClick = { state.clearCurrent(); clearConfirmation = false }) { Text("Clear layout", color = DestructiveInk) } },
        dismissButton = { PresenterTextButton(onClick = { clearConfirmation = false }) { Text("Cancel", color = PresenterInk) } },
    )

    editingSlot?.let { index ->
        if (layout != null) WidgetPicker(index, widgets.filter { layout.slots[index].widgetSize in it.supportedSizes },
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
            Text("Choose presenting view", Modifier.weight(1f), color = PresenterInk, style = MaterialTheme.typography.headlineSmall)
            if (state.selectedLayout != null) IconButton(onClick = state::closePicker) { Icon(Lucide.X, "Back to current layout", tint = PresenterInk) }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 54.dp, vertical = 16.dp), pageSpacing = 16.dp) { page ->
            val layout = presentationLayouts[page % count]
            val highlighted = page == pager.currentPage
            val selection = if (highlighted) {
                Modifier.clickable(
                    enabled = !pager.isScrollInProgress,
                    role = Role.Button,
                    onClickLabel = "Open layout",
                    onClick = { state.select(layout) },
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
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = !pager.isScrollInProgress) {
                Icon(Lucide.ChevronLeft, "Previous layout", tint = PresenterInk)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(selected.name, color = PresenterInk, style = MaterialTheme.typography.titleMedium)
                Text("${pager.currentPage % count + 1} of $count · ${selected.slots.size} ${if (selected.slots.size == 1) "slot" else "slots"}",
                    color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = !pager.isScrollInProgress) {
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
                widgets.forEach { widget ->
                    Row(Modifier.fillMaxWidth().clip(PanelShape).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(role = Role.Button, onClick = { onSelect(widget) }).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(widget.displayName, Modifier.weight(1f))
                        if (widget.id == currentId) Icon(Lucide.Check, "Selected", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
                    }
                }
                if (widgets.isEmpty()) Text("No widgets support this slot size.", color = MutedInk)
            }
        },
        confirmButton = { PresenterTextButton(onClick = onDismiss) { Text("Cancel", color = PresenterInk) } },
    )
}
