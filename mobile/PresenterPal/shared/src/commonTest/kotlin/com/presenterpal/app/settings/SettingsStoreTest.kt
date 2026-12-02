package com.presenterpal.app.settings

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.DefaultDotLevel
import com.presenterpal.app.widgets.laser.FlashlightColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal expect fun createTestSqliteDriver(): SQLiteDriver

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsStoreTest {

    @Test
    fun sqliteStoreStartsWithDefaultsAndPersistsAllSettings() {
        val store = SqliteSettingsStore(":memory:", createTestSqliteDriver())
        try {
            assertEquals(AppSettings(), store.load())

            store.saveHideVolumeNavigationTip(true)
            store.saveTutorialSeen(Tutorial.PEN, true)
            store.saveSelectedLayout("split")
            store.saveSlotAssignment("split", 0, "current-slide")
            store.saveSlotAssignment("split", 1, "speaker-notes")
            store.saveSlotAssignment("quarters", 2, "laser-pointer")
            store.saveLaserSettings(
                LaserSettings(
                    color = FlashlightColor.BLUE,
                    dotLevel = 0.72f,
                    penColor = FlashlightColor.GREEN,
                    penSelected = true,
                ),
            )
            store.saveSpeakerNotesScale(WidgetSize.FULL, 1.8f)
            store.saveSpeakerNotesScale(WidgetSize.QUARTER, 0.75f)

            val loaded = store.load()
            assertTrue(loaded.hideVolumeNavigationTip)
            assertEquals(setOf(Tutorial.PEN), loaded.seenTutorials)
            assertEquals("split", loaded.layout.selectedLayoutId)
            assertEquals(listOf("current-slide", "speaker-notes"), loaded.layout.assignments["split"])
            assertEquals(listOf(null, null, "laser-pointer", null), loaded.layout.assignments["quarters"])
            assertEquals(
                LaserSettings(FlashlightColor.BLUE, 0.72f, FlashlightColor.GREEN, penSelected = true),
                loaded.laser,
            )
            assertEquals(mapOf(WidgetSize.FULL to 1.8f, WidgetSize.QUARTER to 0.75f), loaded.speakerNotesScale)

            store.saveSlotAssignment("split", 0, null)
            assertEquals(listOf(null, "speaker-notes"), store.load().layout.assignments["split"])

            store.clearLayoutSlots("split")
            val afterClear = store.load()
            assertEquals("split", afterClear.layout.selectedLayoutId)
            assertNull(afterClear.layout.assignments["split"])
            assertEquals(listOf(null, null, "laser-pointer", null), afterClear.layout.assignments["quarters"])
        } finally {
            store.close()
        }
    }

    @Test
    fun sqliteStoreIgnoresInvalidRowsAndClampsOutOfRangeValues() {
        val store = SqliteSettingsStore(":memory:", createTestSqliteDriver())
        try {
            store.saveSelectedLayout("missing-layout")
            store.saveSlotAssignment("focus", 0, "unknown-widget")
            store.saveSlotAssignment("focus", 9, "current-slide")
            store.saveLaserSettings(LaserSettings(FlashlightColor.YELLOW, 2.5f, FlashlightColor.BLUE, false))
            store.saveSpeakerNotesScale(WidgetSize.HALF, 9f)
            store.saveSpeakerNotesScale(WidgetSize.QUARTER, 0.1f)

            val loaded = store.load()
            assertNull(loaded.layout.selectedLayoutId)
            assertTrue(loaded.layout.assignments.isEmpty())
            assertEquals(1f, loaded.laser.dotLevel)
            assertEquals(MaxSpeakerNotesScale, loaded.speakerNotesScale[WidgetSize.HALF])
            assertEquals(MinSpeakerNotesScale, loaded.speakerNotesScale[WidgetSize.QUARTER])
        } finally {
            store.close()
        }
    }

    @Test
    fun sqliteStoreReopensAndHandlesCorruptValuesSafely() {
        val conn = createTestSqliteDriver().open(":memory:")
        val nonClosing = object : SQLiteConnection by conn {
            override fun close() {}
        }
        val driver = object : SQLiteDriver {
            override fun open(fileName: String) = nonClosing
        }
        try {
            val firstSession = SqliteSettingsStore(":memory:", driver)
            firstSession.saveHideVolumeNavigationTip(true)
            firstSession.saveTutorialSeen(Tutorial.LASER, true)
            firstSession.saveTutorialSeen(Tutorial.PEN, true)
            firstSession.saveTutorialSeen(Tutorial.PEN, false)
            firstSession.saveSelectedLayout("split")
            firstSession.saveSlotAssignment("split", 0, "current-slide")
            firstSession.saveLaserSettings(LaserSettings(FlashlightColor.GREEN, 0.5f, FlashlightColor.YELLOW, true))
            firstSession.saveSpeakerNotesScale(WidgetSize.FULL, 1.5f)
            firstSession.close()

            // Simulate corrupt/unknown values written to the persisted tables.
            conn.execSQL("INSERT OR REPLACE INTO app_settings (key, value) VALUES ('laser_color', 'OCTARINE')")
            conn.execSQL("INSERT OR REPLACE INTO app_settings (key, value) VALUES ('laser_dot_level', 'NaN')")
            conn.execSQL("INSERT OR REPLACE INTO app_settings (key, value) VALUES ('pen_selected', 'not-a-bool')")
            conn.execSQL("INSERT OR REPLACE INTO speaker_notes_scale (widget_size, font_multiplier) VALUES ('UNKNOWN', 2.0)")

            val reopened = SqliteSettingsStore(":memory:", driver).load()
            assertTrue(reopened.hideVolumeNavigationTip)
            assertEquals(setOf(Tutorial.LASER), reopened.seenTutorials)
            assertEquals("split", reopened.layout.selectedLayoutId)
            assertEquals(listOf("current-slide", null), reopened.layout.assignments["split"])
            assertEquals(FlashlightColor.RED, reopened.laser.color)
            assertEquals(DefaultDotLevel, reopened.laser.dotLevel)
            assertEquals(FlashlightColor.YELLOW, reopened.laser.penColor)
            assertFalse(reopened.laser.penSelected)
            assertEquals(mapOf(WidgetSize.FULL to 1.5f), reopened.speakerNotesScale)
        } finally {
            conn.close()
        }
    }

    @Test
    fun controllerDebouncesContinuousWritesAndFlushesPendingOnClose() = runTest {
        val backing = RecordingSettingsStore()
        val controller = SettingsController(
            store = backing,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            debounceMillis = 250L,
        )

        controller.hideVolumeNavigationTip()
        controller.setLaserDotLevel(0.4f)
        controller.setLaserDotLevel(0.6f)
        controller.setLaserDotLevel(0.85f)
        runCurrent()
        assertTrue(controller.current.hideVolumeNavigationTip)
        assertTrue(backing.load().hideVolumeNavigationTip)
        assertEquals(0, backing.laserSaves)

        advanceTimeBy(250L)
        runCurrent()
        assertEquals(1, backing.laserSaves)
        assertEquals(0.85f, backing.load().laser.dotLevel)

        controller.setLaserDotLevel(0.9f)
        controller.setSpeakerNotesScale(WidgetSize.FULL, 2.2f)
        runCurrent()
        assertEquals(1, backing.laserSaves)
        assertEquals(0, backing.scaleSaves)

        controller.close()
        advanceUntilIdle()
        assertEquals(2, backing.laserSaves)
        assertEquals(1, backing.scaleSaves)
        assertEquals(0.9f, backing.load().laser.dotLevel)
        assertEquals(2.2f, backing.load().speakerNotesScale[WidgetSize.FULL])
        assertTrue(backing.closed)
    }

    @Test
    fun controllerMarksTutorialsSeenAndResetsAllTips() = runTest {
        val backing = RecordingSettingsStore()
        val controller = SettingsController(store = backing, ioDispatcher = StandardTestDispatcher(testScheduler))

        controller.markTutorialSeen(Tutorial.LASER)
        controller.hideVolumeNavigationTip()
        runCurrent()
        assertEquals(setOf(Tutorial.LASER), controller.current.seenTutorials)
        assertEquals(setOf(Tutorial.LASER), backing.load().seenTutorials)

        controller.markTutorialSeen(Tutorial.PEN)
        controller.resetTips()
        runCurrent()
        assertEquals(emptySet(), controller.current.seenTutorials)
        assertFalse(controller.current.hideVolumeNavigationTip)
        assertEquals(emptySet(), backing.load().seenTutorials)
        assertFalse(backing.load().hideVolumeNavigationTip)

        controller.close()
        advanceUntilIdle()
    }

    @Test
    fun tutorialSeenBeforeLoadIsNotOverwrittenByLoadedSettings() = runTest {
        val backing = RecordingSettingsStore()
        val controller = SettingsController(store = backing, ioDispatcher = StandardTestDispatcher(testScheduler))

        controller.markTutorialSeen(Tutorial.PEN)
        runCurrent()
        assertTrue(controller.loaded)
        assertEquals(setOf(Tutorial.PEN), controller.current.seenTutorials)

        controller.close()
        advanceUntilIdle()
    }

    @Test
    fun orderedQueuePreservesWriteOrderAndDrainsSlowSavesBeforeClosing() = runTest {
        withContext(Dispatchers.Default) {
            val backing = SlowRecordingSettingsStore(delayPerSaveMillis = 15L)
            val controller = SettingsController(
                store = backing,
                ioDispatcher = Dispatchers.Default,
                debounceMillis = 10L,
            )

            controller.selectLayout("split")
            controller.assignSlot("split", 0, "current-slide")
            controller.selectLayout("focus")
            controller.setLaserColor(FlashlightColor.BLUE)
            controller.setLaserDotLevel(0.9f)
            controller.close()
            controller.awaitClosed()

            assertTrue(backing.closed)
            assertEquals("close", backing.events.last())
            val layoutUpdates = backing.events.filter { it.startsWith("layout:") }
            assertEquals(listOf("layout:split", "layout:focus"), layoutUpdates)
            val persisted = backing.load()
            assertEquals("focus", persisted.layout.selectedLayoutId)
            assertEquals(listOf("current-slide"), persisted.layout.assignments["split"])
            assertEquals(FlashlightColor.BLUE, persisted.laser.color)
            assertEquals(0.9f, persisted.laser.dotLevel)
        }
    }

    @Test
    fun immediateLaserUpdateSupersedesPendingDebouncedDotLevel() = runTest {
        withContext(Dispatchers.Default) {
            val backing = SlowRecordingSettingsStore(delayPerSaveMillis = 5L)
            val controller = SettingsController(
                store = backing,
                ioDispatcher = Dispatchers.Default,
                debounceMillis = 15L,
            )

            controller.setLaserDotLevel(0.8f)
            controller.setLaserColor(FlashlightColor.GREEN)
            controller.close()
            controller.awaitClosed()

            val persisted = backing.load()
            assertEquals(FlashlightColor.GREEN, persisted.laser.color)
            assertEquals(0.8f, persisted.laser.dotLevel)
        }
    }

    @Test
    fun controllerLoadsOffCallerThreadAndReportsStorageErrors() = runTest {
        val loaded = AppSettings(
            layout = SavedLayoutSettings(selectedLayoutId = "split"),
            laser = LaserSettings(color = FlashlightColor.YELLOW, dotLevel = 0.6f),
            speakerNotesScale = mapOf(WidgetSize.FULL to 1.4f),
            hideVolumeNavigationTip = true,
        )
        var loads = 0
        var failNextSave = true
        val errors = mutableListOf<String>()
        val store = object : SettingsStore {
            private val memory = MemorySettingsStore(loaded)
            override fun load(): AppSettings {
                loads++
                return memory.load()
            }

            override fun saveHideVolumeNavigationTip(hidden: Boolean) = memory.saveHideVolumeNavigationTip(hidden)
            override fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean) = memory.saveTutorialSeen(tutorial, seen)

            override fun saveSelectedLayout(layoutId: String?) {
                if (failNextSave) throw IllegalStateException("disk full")
                memory.saveSelectedLayout(layoutId)
            }

            override fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?) =
                memory.saveSlotAssignment(layoutId, slotIndex, widgetId)

            override fun clearLayoutSlots(layoutId: String) = memory.clearLayoutSlots(layoutId)
            override fun saveLaserSettings(laser: LaserSettings) = memory.saveLaserSettings(laser)
            override fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float) =
                memory.saveSpeakerNotesScale(size, multiplier)
        }

        val controller = SettingsController(
            store = store,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onStorageError = { action, error -> errors += "$action:${error.message}" },
        )
        assertEquals(0, loads)
        assertFalse(controller.loaded)

        runCurrent()
        assertEquals(1, loads)
        assertTrue(controller.loaded)
        assertTrue(controller.current.hideVolumeNavigationTip)
        assertEquals("split", controller.current.layout.selectedLayoutId)
        assertEquals(0.6f, controller.current.laser.dotLevel)

        controller.selectLayout("focus")
        runCurrent()
        assertEquals(listOf("save:disk full"), errors)
        assertTrue(controller.storageWarning.isNotEmpty())
        assertEquals("focus", controller.current.layout.selectedLayoutId)

        // Unrelated successful save must keep the failed layout pending and preserve the warning.
        controller.setLaserColor(FlashlightColor.BLUE)
        runCurrent()
        assertEquals(FlashlightColor.BLUE, store.load().laser.color)
        assertEquals("split", store.load().layout.selectedLayoutId)
        assertTrue(controller.storageWarning.isNotEmpty())

        // Once storage recovers, retrying persists the failed layout and clears the warning.
        failNextSave = false
        controller.setLaserColor(FlashlightColor.GREEN)
        runCurrent()
        assertEquals("", controller.storageWarning)
        assertEquals("focus", store.load().layout.selectedLayoutId)
        assertEquals(FlashlightColor.GREEN, store.load().laser.color)

        controller.close()
        advanceUntilIdle()
    }

    @Test
    fun controllerReportsLoadErrorsWithoutBlockingWorkspace() = runTest {
        val errors = mutableListOf<String>()
        val failingStore = object : SettingsStore {
            override fun load(): AppSettings = throw IllegalStateException("corrupt header")
            override fun saveHideVolumeNavigationTip(hidden: Boolean) {}
            override fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean) {}

            override fun saveSelectedLayout(layoutId: String?) {}
            override fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?) {}
            override fun clearLayoutSlots(layoutId: String) {}
            override fun saveLaserSettings(laser: LaserSettings) {}
            override fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float) {}
        }

        val controller = SettingsController(
            store = failingStore,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            onStorageError = { action, error -> errors += "$action:${error.message}" },
        )
        runCurrent()

        assertTrue(controller.loaded)
        assertEquals(AppSettings(), controller.current)
        assertEquals(listOf("load:corrupt header"), errors)
        assertTrue(controller.storageWarning.isNotEmpty())

        controller.close()
        advanceUntilIdle()
    }

    private class SlowRecordingSettingsStore(private val delayPerSaveMillis: Long) : SettingsStore {
        private val memory = MemorySettingsStore()
        val events = mutableListOf<String>()
        var closed = false

        private fun pause() {
            val end = TimeSource.Monotonic.markNow() + delayPerSaveMillis.milliseconds
            while (!end.hasPassedNow()) { /* Busy-wait so each write blocks the queue consumer. */ }
        }

        override fun load() = memory.load()
        override fun saveHideVolumeNavigationTip(hidden: Boolean) = memory.saveHideVolumeNavigationTip(hidden)
        override fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean) = memory.saveTutorialSeen(tutorial, seen)

        override fun saveSelectedLayout(layoutId: String?) {
            pause()
            events += "layout:$layoutId"
            memory.saveSelectedLayout(layoutId)
        }

        override fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?) {
            pause()
            events += "slot:$layoutId:$slotIndex:$widgetId"
            memory.saveSlotAssignment(layoutId, slotIndex, widgetId)
        }

        override fun clearLayoutSlots(layoutId: String) {
            pause()
            events += "clear:$layoutId"
            memory.clearLayoutSlots(layoutId)
        }

        override fun saveLaserSettings(laser: LaserSettings) {
            pause()
            events += "laser:${laser.color}:${laser.dotLevel}"
            memory.saveLaserSettings(laser)
        }

        override fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float) {
            pause()
            events += "scale:$size:$multiplier"
            memory.saveSpeakerNotesScale(size, multiplier)
        }

        override fun close() {
            events += "close"
            closed = true
        }
    }

    private class RecordingSettingsStore : SettingsStore {
        private val memory = MemorySettingsStore()
        var laserSaves = 0
        var scaleSaves = 0
        var closed = false

        override fun load() = memory.load()
        override fun saveHideVolumeNavigationTip(hidden: Boolean) = memory.saveHideVolumeNavigationTip(hidden)
        override fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean) = memory.saveTutorialSeen(tutorial, seen)

        override fun saveSelectedLayout(layoutId: String?) = memory.saveSelectedLayout(layoutId)
        override fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?) =
            memory.saveSlotAssignment(layoutId, slotIndex, widgetId)

        override fun clearLayoutSlots(layoutId: String) = memory.clearLayoutSlots(layoutId)

        override fun saveLaserSettings(laser: LaserSettings) {
            laserSaves++
            memory.saveLaserSettings(laser)
        }

        override fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float) {
            scaleSaves++
            memory.saveSpeakerNotesScale(size, multiplier)
        }

        override fun close() {
            closed = true
        }
    }
}
