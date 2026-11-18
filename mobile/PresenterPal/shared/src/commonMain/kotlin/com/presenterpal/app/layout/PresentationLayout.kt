package com.presenterpal.app.layout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.listSaver
import com.presenterpal.app.settings.SavedLayoutSettings
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets

/** Vertical proportions; a three-quarter slot uses the existing HALF widget rendering. */
data class LayoutSlot(val quarters: Int) {
    val widgetSize: WidgetSize get() = when (quarters) {
        4 -> WidgetSize.FULL
        1 -> WidgetSize.QUARTER
        else -> WidgetSize.HALF
    }
}

data class PresentationLayout(val id: String, val name: String, val slots: List<LayoutSlot>)

val presentationLayouts = listOf(
    PresentationLayout("focus", "Focus", listOf(4)),
    PresentationLayout("split", "Split", listOf(2, 2)),
    PresentationLayout("top-heavy", "Large on top", listOf(2, 1, 1)),
    PresentationLayout("bottom-focus", "Focus below", listOf(1, 3)),
    PresentationLayout("top-focus", "Focus above", listOf(3, 1)),
    PresentationLayout("middle-heavy", "Large in the middle", listOf(1, 2, 1)),
    PresentationLayout("bottom-heavy", "Large below", listOf(1, 1, 2)),
    PresentationLayout("quarters", "Four equal", listOf(1, 1, 1, 1)),
)

private fun PresentationLayout(id: String, name: String, proportions: List<Int>) =
    PresentationLayout(id, name, proportions.map(::LayoutSlot))

/** Assignments belong to a layout, so browsing or clearing another layout never destroys them. */
class PresentationLayoutState(
    initial: SavedLayoutSettings = SavedLayoutSettings(),
    private val onSelectLayout: (String) -> Unit = {},
    private val onAssignSlot: (layoutId: String, slot: Int, widgetId: String?) -> Unit = { _, _, _ -> },
    private val onClearLayout: (String) -> Unit = {},
) {
    var selectedId by mutableStateOf(
        initial.selectedLayoutId?.takeIf { id -> presentationLayouts.any { it.id == id } },
    )
        private set
    var choosingLayout by mutableStateOf(selectedId == null)
        private set
    private var assignments by mutableStateOf(validatedAssignments(initial.assignments))

    val selectedLayout get() = presentationLayouts.find { it.id == selectedId }

    fun widgetsFor(layout: PresentationLayout): List<String?> =
        assignments[layout.id] ?: List(layout.slots.size) { null }

    fun select(layout: PresentationLayout) {
        selectedId = layout.id
        choosingLayout = false
        onSelectLayout(layout.id)
    }

    fun showPicker() { choosingLayout = true }
    fun closePicker() { if (selectedLayout != null) choosingLayout = false }

    fun assign(slot: Int, widget: PresenterWidget?) {
        val layout = selectedLayout ?: return
        if (slot !in layout.slots.indices) return
        if (widget != null && layout.slots[slot].widgetSize !in widget.supportedSizes) return
        val updated = widgetsFor(layout).toMutableList()
        updated[slot] = widget?.id
        assignments = assignments + (layout.id to updated)
        onAssignSlot(layout.id, slot, widget?.id)
    }

    fun clearCurrent() {
        val layout = selectedLayout ?: return
        assignments = assignments - layout.id
        onClearLayout(layout.id)
    }

    fun availableWidgets(slot: Int, widgets: List<PresenterWidget> = allWidgets): List<PresenterWidget> {
        val layout = selectedLayout ?: return emptyList()
        if (slot !in layout.slots.indices) return emptyList()
        val otherAssigned = widgetsFor(layout).filterIndexed { index, id -> index != slot && id != null }.toSet()
        return widgets.filter { it.id !in otherAssigned && layout.slots[slot].widgetSize in it.supportedSizes }
    }

    companion object {
        private fun validatedAssignments(raw: Map<String, List<String?>>): Map<String, List<String?>> =
            presentationLayouts.associate { layout ->
                val saved = raw[layout.id].orEmpty()
                layout.id to List(layout.slots.size) { index -> saved.getOrNull(index) }
            }

        fun saver(
            onSelectLayout: (String) -> Unit = {},
            onAssignSlot: (layoutId: String, slot: Int, widgetId: String?) -> Unit = { _, _, _ -> },
            onClearLayout: (String) -> Unit = {},
        ) = listSaver<PresentationLayoutState, String>(
            save = { state ->
                listOf(state.selectedId.orEmpty(), state.choosingLayout.toString()) +
                    presentationLayouts.flatMap { state.widgetsFor(it).map { id -> id.orEmpty() } }
            },
            restore = { saved ->
                val restoredId = saved.firstOrNull()?.takeIf { id -> presentationLayouts.any { it.id == id } }
                var offset = 2
                val restoredAssignments = presentationLayouts.associate { layout ->
                    layout.id to List(layout.slots.size) {
                        saved.getOrNull(offset++)?.takeIf(String::isNotEmpty)
                    }
                }
                PresentationLayoutState(
                    initial = SavedLayoutSettings(restoredId, restoredAssignments),
                    onSelectLayout = onSelectLayout,
                    onAssignSlot = onAssignSlot,
                    onClearLayout = onClearLayout,
                ).apply {
                    choosingLayout = restoredId == null || saved.getOrNull(1) != "false"
                }
            },
        )

        val Saver = saver()
    }
}
