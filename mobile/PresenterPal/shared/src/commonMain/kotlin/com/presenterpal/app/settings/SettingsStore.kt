package com.presenterpal.app.settings

import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.DefaultDotLevel
import com.presenterpal.app.widgets.laser.FlashlightColor

const val MinSpeakerNotesScale = 0.5f
const val MaxSpeakerNotesScale = 4f

data class LaserSettings(
    val color: FlashlightColor = FlashlightColor.RED,
    val dotLevel: Float = DefaultDotLevel,
    val penColor: FlashlightColor = FlashlightColor.RED,
    val penSelected: Boolean = false,
)

/** One-time walkthroughs shown the first time a tool can be used. */
enum class Tutorial { LASER, PEN }

data class SavedLayoutSettings(
    val selectedLayoutId: String? = null,
    val assignments: Map<String, List<String?>> = emptyMap(),
)

data class AppSettings(
    val layout: SavedLayoutSettings = SavedLayoutSettings(),
    val laser: LaserSettings = LaserSettings(),
    val speakerNotesScale: Map<WidgetSize, Float> = emptyMap(),
    val hideVolumeNavigationTip: Boolean = false,
    val seenTutorials: Set<Tutorial> = emptySet(),
)

interface SettingsStore {
    fun load(): AppSettings
    fun saveHideVolumeNavigationTip(hidden: Boolean)
    fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean)
    fun saveSelectedLayout(layoutId: String?)
    fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?)
    fun clearLayoutSlots(layoutId: String)
    fun saveLaserSettings(laser: LaserSettings)
    fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float)
    fun close() {}
}

internal class MemorySettingsStore(private var data: AppSettings = AppSettings()) : SettingsStore {
    override fun load(): AppSettings = data

    override fun saveHideVolumeNavigationTip(hidden: Boolean) {
        data = data.copy(hideVolumeNavigationTip = hidden)
    }

    override fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean) {
        data = data.copy(seenTutorials = if (seen) data.seenTutorials + tutorial else data.seenTutorials - tutorial)
    }

    override fun saveSelectedLayout(layoutId: String?) {
        data = data.copy(layout = data.layout.copy(selectedLayoutId = layoutId))
    }

    override fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?) {
        val current = data.layout.assignments[layoutId].orEmpty().toMutableList()
        while (current.size <= slotIndex) current.add(null)
        current[slotIndex] = widgetId
        data = data.copy(layout = data.layout.copy(assignments = data.layout.assignments + (layoutId to current)))
    }

    override fun clearLayoutSlots(layoutId: String) {
        data = data.copy(layout = data.layout.copy(assignments = data.layout.assignments - layoutId))
    }

    override fun saveLaserSettings(laser: LaserSettings) {
        data = data.copy(laser = laser)
    }

    override fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float) {
        data = data.copy(speakerNotesScale = data.speakerNotesScale + (size to multiplier))
    }
}
