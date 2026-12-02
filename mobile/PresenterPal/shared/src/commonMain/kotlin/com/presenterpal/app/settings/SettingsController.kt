package com.presenterpal.app.settings

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.FlashlightColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

val LocalSettings = compositionLocalOf { SettingsController() }

/** Coordinates settings state with off-thread SQLite loads, ordered writes, and failed-save retries. */
class SettingsController(
    private val store: SettingsStore = MemorySettingsStore(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val debounceMillis: Long = 250L,
    private val onStorageError: (String, Exception) -> Unit = { action, error ->
        println("PresenterPal settings $action failed: ${error.message ?: error}")
    },
) {
    private sealed interface DirtyKey {
        data object VolumeNavigationTip : DirtyKey
        data class TutorialSeen(val tutorial: Tutorial) : DirtyKey
        data object SelectedLayout : DirtyKey
        data class ClearLayout(val layoutId: String) : DirtyKey
        data class Slot(val layoutId: String, val slotIndex: Int) : DirtyKey
        data object Laser : DirtyKey
        data class SpeakerNotesScale(val size: WidgetSize) : DirtyKey
    }

    private sealed interface SaveOp {
        data class VolumeNavigationTip(val hidden: Boolean) : SaveOp
        data class TutorialSeen(val tutorial: Tutorial, val seen: Boolean) : SaveOp
        data class SelectedLayout(val layoutId: String?) : SaveOp
        data class SlotAssignment(val layoutId: String, val slotIndex: Int, val widgetId: String?) : SaveOp
        data class ClearLayout(val layoutId: String) : SaveOp
        data class Laser(val laser: LaserSettings, val generation: Long) : SaveOp
        data class SpeakerNotes(val scales: Map<WidgetSize, Float>, val generation: Long) : SaveOp
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val writeQueue = Channel<SaveOp>(Channel.UNLIMITED)
    private val pending = LinkedHashMap<DirtyKey, () -> Unit>()
    private var loadFailed = false
    private var closed = false
    private var laserDebounceJob: Job? = null
    private var notesDebounceJob: Job? = null

    @Volatile
    private var laserGeneration = 0L

    @Volatile
    private var notesGeneration = 0L

    @Volatile
    private var layoutMutatedBeforeLoad = false

    @Volatile
    private var laserMutatedBeforeLoad = false

    @Volatile
    private var volumeTipMutatedBeforeLoad = false

    @Volatile
    private var tutorialsMutatedBeforeLoad = false

    var loaded by mutableStateOf(false)
        private set

    var current by mutableStateOf(AppSettings())
        private set

    var storageWarning by mutableStateOf("")
        private set

    private val drainJob = scope.launch {
        try {
            loadInitialSettings()
            for (op in writeQueue) {
                recordPending(op)
                flushPending()
            }
            if (pending.isNotEmpty()) flushPending()
        } finally {
            withContext(NonCancellable) {
                try {
                    store.close()
                } catch (error: Exception) {
                    onStorageError("close", error)
                }
            }
            scope.cancel()
        }
    }

    fun hideVolumeNavigationTip() {
        if (closed || current.hideVolumeNavigationTip) return
        volumeTipMutatedBeforeLoad = true
        current = current.copy(hideVolumeNavigationTip = true)
        enqueue(SaveOp.VolumeNavigationTip(true))
    }

    fun markTutorialSeen(tutorial: Tutorial) {
        if (closed || tutorial in current.seenTutorials) return
        tutorialsMutatedBeforeLoad = true
        current = current.copy(seenTutorials = current.seenTutorials + tutorial)
        enqueue(SaveOp.TutorialSeen(tutorial, true))
    }

    /** Brings back every one-time tip: the laser and pen walkthroughs and the volume-button hint. */
    fun resetTips() {
        if (closed) return
        tutorialsMutatedBeforeLoad = true
        volumeTipMutatedBeforeLoad = true
        current = current.copy(seenTutorials = emptySet(), hideVolumeNavigationTip = false)
        Tutorial.entries.forEach { enqueue(SaveOp.TutorialSeen(it, false)) }
        enqueue(SaveOp.VolumeNavigationTip(false))
    }

    fun selectLayout(layoutId: String) {
        if (closed) return
        layoutMutatedBeforeLoad = true
        current = current.copy(layout = current.layout.copy(selectedLayoutId = layoutId))
        enqueue(SaveOp.SelectedLayout(layoutId))
    }

    fun assignSlot(layoutId: String, slotIndex: Int, widgetId: String?) {
        if (closed) return
        layoutMutatedBeforeLoad = true
        val updated = current.layout.assignments[layoutId].orEmpty().toMutableList()
        while (updated.size <= slotIndex) updated.add(null)
        updated[slotIndex] = widgetId
        current = current.copy(
            layout = current.layout.copy(assignments = current.layout.assignments + (layoutId to updated)),
        )
        enqueue(SaveOp.SlotAssignment(layoutId, slotIndex, widgetId))
    }

    fun clearLayout(layoutId: String) {
        if (closed) return
        layoutMutatedBeforeLoad = true
        current = current.copy(
            layout = current.layout.copy(assignments = current.layout.assignments - layoutId),
        )
        enqueue(SaveOp.ClearLayout(layoutId))
    }

    fun setLaserColor(color: FlashlightColor) {
        if (current.laser.color == color) return
        updateLaserImmediate(current.laser.copy(color = color))
    }

    fun setPenColor(color: FlashlightColor) {
        if (current.laser.penColor == color) return
        updateLaserImmediate(current.laser.copy(penColor = color))
    }

    fun setPenSelected(selected: Boolean) {
        if (current.laser.penSelected == selected) return
        updateLaserImmediate(current.laser.copy(penSelected = selected))
    }

    fun setLaserDotLevel(level: Float) {
        if (closed) return
        val clamped = level.coerceIn(0f, 1f)
        if (current.laser.dotLevel == clamped) return
        laserMutatedBeforeLoad = true
        val snapshot = current.laser.copy(dotLevel = clamped)
        current = current.copy(laser = snapshot)
        val gen = ++laserGeneration
        laserDebounceJob?.cancel()
        laserDebounceJob = scope.launch {
            delay(debounceMillis)
            enqueue(SaveOp.Laser(snapshot, gen))
        }
    }

    fun setSpeakerNotesScale(size: WidgetSize, multiplier: Float) {
        if (closed) return
        val clamped = multiplier.coerceIn(MinSpeakerNotesScale, MaxSpeakerNotesScale)
        if (current.speakerNotesScale[size] == clamped) return
        val snapshot = current.speakerNotesScale + (size to clamped)
        current = current.copy(speakerNotesScale = snapshot)
        val gen = ++notesGeneration
        notesDebounceJob?.cancel()
        notesDebounceJob = scope.launch {
            delay(debounceMillis)
            enqueue(SaveOp.SpeakerNotes(snapshot, gen))
        }
    }

    fun close() {
        if (closed) return
        closed = true
        takePendingLaser()?.let { enqueue(SaveOp.Laser(it, laserGeneration)) }
        takePendingScales()?.let { enqueue(SaveOp.SpeakerNotes(it, notesGeneration)) }
        writeQueue.close()
    }

    internal suspend fun awaitClosed() {
        drainJob.join()
    }

    private fun loadInitialSettings() {
        try {
            val loadedSettings = store.load()
            Snapshot.withMutableSnapshot {
                current = AppSettings(
                    layout = if (layoutMutatedBeforeLoad) current.layout else loadedSettings.layout,
                    laser = if (laserMutatedBeforeLoad) current.laser else loadedSettings.laser,
                    speakerNotesScale = loadedSettings.speakerNotesScale + current.speakerNotesScale,
                    hideVolumeNavigationTip = if (volumeTipMutatedBeforeLoad) current.hideVolumeNavigationTip
                        else loadedSettings.hideVolumeNavigationTip,
                    seenTutorials = if (tutorialsMutatedBeforeLoad) current.seenTutorials
                        else loadedSettings.seenTutorials,
                )
                loaded = true
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            loadFailed = true
            onStorageError("load", error)
            Snapshot.withMutableSnapshot {
                storageWarning = "Settings could not be loaded on this phone."
                loaded = true
            }
        }
    }

    private fun recordPending(op: SaveOp) {
        when (op) {
            is SaveOp.VolumeNavigationTip ->
                pending[DirtyKey.VolumeNavigationTip] = { store.saveHideVolumeNavigationTip(op.hidden) }
            is SaveOp.TutorialSeen ->
                pending[DirtyKey.TutorialSeen(op.tutorial)] = { store.saveTutorialSeen(op.tutorial, op.seen) }
            is SaveOp.SelectedLayout ->
                pending[DirtyKey.SelectedLayout] = { store.saveSelectedLayout(op.layoutId) }
            is SaveOp.ClearLayout -> {
                pending.keys.removeAll { it is DirtyKey.Slot && it.layoutId == op.layoutId }
                pending[DirtyKey.ClearLayout(op.layoutId)] = { store.clearLayoutSlots(op.layoutId) }
            }
            is SaveOp.SlotAssignment ->
                pending[DirtyKey.Slot(op.layoutId, op.slotIndex)] = {
                    store.saveSlotAssignment(op.layoutId, op.slotIndex, op.widgetId)
                }
            is SaveOp.Laser ->
                if (op.generation == laserGeneration) {
                    pending[DirtyKey.Laser] = { store.saveLaserSettings(op.laser) }
                }
            is SaveOp.SpeakerNotes ->
                if (op.generation == notesGeneration) {
                    op.scales.forEach { (size, scale) ->
                        pending[DirtyKey.SpeakerNotesScale(size)] = { store.saveSpeakerNotesScale(size, scale) }
                    }
                }
        }
    }

    private fun flushPending() {
        // Copy key/value pairs: native map entries are invalidated when a successful write is removed.
        for ((key, write) in pending.toList()) {
            // Keep slot assignments behind a failed layout clear so retrying the clear later cannot wipe them.
            if (key is DirtyKey.Slot && DirtyKey.ClearLayout(key.layoutId) in pending) continue
            try {
                write()
                pending.remove(key)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onStorageError("save", error)
            }
        }
        val nextWarning = when {
            pending.isNotEmpty() -> "Settings could not be saved on this phone."
            loadFailed -> "Settings could not be loaded on this phone."
            else -> ""
        }
        if (nextWarning != storageWarning) {
            Snapshot.withMutableSnapshot { storageWarning = nextWarning }
        }
    }

    private fun updateLaserImmediate(updated: LaserSettings) {
        if (closed) return
        laserMutatedBeforeLoad = true
        current = current.copy(laser = updated)
        val gen = ++laserGeneration
        laserDebounceJob?.cancel()
        laserDebounceJob = null
        enqueue(SaveOp.Laser(updated, gen))
    }

    private fun takePendingLaser(): LaserSettings? {
        val job = laserDebounceJob ?: return null
        laserDebounceJob = null
        if (!job.isActive) return null
        laserGeneration++
        job.cancel()
        return current.laser
    }

    private fun takePendingScales(): Map<WidgetSize, Float>? {
        val job = notesDebounceJob ?: return null
        notesDebounceJob = null
        if (!job.isActive) return null
        notesGeneration++
        job.cancel()
        return current.speakerNotesScale
    }

    private fun enqueue(op: SaveOp) {
        writeQueue.trySend(op)
    }
}
