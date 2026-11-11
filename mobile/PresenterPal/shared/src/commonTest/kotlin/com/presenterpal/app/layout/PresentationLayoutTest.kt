package com.presenterpal.app.layout

import androidx.compose.runtime.saveable.SaverScope
import com.presenterpal.app.widgets.core.allWidgets
import kotlin.test.*

class PresentationLayoutTest {
    @Test fun layoutsFillTheScreenAndCoverTheRequestedArrangements() {
        assertEquals(8, presentationLayouts.map { it.id }.distinct().size)
        presentationLayouts.forEach { layout ->
            assertEquals(4, layout.slots.sumOf { it.quarters })
            assertTrue(layout.slots.all { it.quarters in 1..4 })
            assertTrue(layout.slots.all { slot -> allWidgets.any { slot.widgetSize in it.supportedSizes } })
        }
        val proportions = presentationLayouts.map { it.slots.map(LayoutSlot::quarters) }
        listOf(listOf(4), listOf(2, 2), listOf(2, 1, 1), listOf(1, 3)).forEach { assertTrue(it in proportions) }
    }

    @Test fun freshLayoutsStayEmptyUntilAssignedAndSwitchingPreservesChoices() {
        val state = PresentationLayoutState()
        assertTrue(state.choosingLayout)
        assertNull(state.selectedLayout)
        val first = presentationLayouts[0]
        val second = presentationLayouts[1]
        state.select(first)
        assertEquals(listOf(null), state.widgetsFor(first))
        state.assign(0, allWidgets[0])
        state.showPicker()
        state.closePicker()
        assertEquals(first, state.selectedLayout)
        assertEquals(listOf(allWidgets[0].id), state.widgetsFor(first))
        state.select(second)
        assertEquals(listOf(null, null), state.widgetsFor(second))
        state.assign(1, allWidgets[1])
        state.clearCurrent()
        assertEquals(listOf(null, null), state.widgetsFor(second))
        state.select(first)
        assertEquals(listOf(allWidgets[0].id), state.widgetsFor(first))
        state.assign(0, null)
        assertEquals(listOf(null), state.widgetsFor(first))
    }

    @Test fun savedConfigurationRestoresSelectedLayoutAndIndependentAssignments() {
        val state = PresentationLayoutState()
        state.select(presentationLayouts[1])
        state.assign(1, allWidgets[0])
        state.select(presentationLayouts[7])
        state.assign(3, allWidgets[1])
        state.showPicker()
        val saved = with(PresentationLayoutState.Saver) { SaverScope { true }.save(state) }
        val restored = assertNotNull(PresentationLayoutState.Saver.restore(assertNotNull(saved)))
        assertEquals(state.selectedId, restored.selectedId)
        assertTrue(restored.choosingLayout)
        presentationLayouts.forEach { assertEquals(state.widgetsFor(it), restored.widgetsFor(it)) }
    }

    @Test fun availableWidgetsExcludesChoicesInOtherSlotsAndRestoresOnUnassign() {
        val state = PresentationLayoutState()
        val split = presentationLayouts[1]
        state.select(split)

        assertEquals(allWidgets, state.availableWidgets(0))
        assertEquals(allWidgets, state.availableWidgets(1))

        val chosen = allWidgets[0]
        state.assign(0, chosen)
        assertFalse(chosen in state.availableWidgets(1))
        assertEquals(allWidgets - chosen, state.availableWidgets(1))
        assertTrue(chosen in state.availableWidgets(0))

        val second = allWidgets[1]
        state.assign(1, second)
        assertFalse(second in state.availableWidgets(0))
        assertFalse(chosen in state.availableWidgets(1))

        state.assign(0, null)
        assertTrue(chosen in state.availableWidgets(1))

        state.clearCurrent()
        assertEquals(allWidgets, state.availableWidgets(0))
        assertEquals(allWidgets, state.availableWidgets(1))
    }
}
