package com.presenterpal.app.settings

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.presenterpal.app.layout.presentationLayouts
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets
import com.presenterpal.app.widgets.laser.DefaultDotLevel
import com.presenterpal.app.widgets.laser.FlashlightColor

private const val KeyHideVolumeNavigationTip = "hide_volume_navigation_tip"
private const val KeySelectedLayout = "selected_layout_id"
private const val KeyLaserColor = "laser_color"
private const val KeyLaserDotLevel = "laser_dot_level"
private const val KeyPenColor = "pen_color"
private const val KeyPenSelected = "pen_selected"

private fun tutorialKey(tutorial: Tutorial) = "tutorial_seen_${tutorial.name.lowercase()}"

/** Local SQLite backing for layout selection, widget slots, laser/pen preferences, and speaker notes scale. */
class SqliteSettingsStore(
    private val path: String,
    private val driver: SQLiteDriver = BundledSQLiteDriver(),
) : SettingsStore {
    private var connection: SQLiteConnection? = null

    private fun openConnection(): SQLiteConnection {
        connection?.let { return it }
        return driver.open(path).also { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS app_settings (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS layout_slots (" +
                    "layout_id TEXT NOT NULL, slot_index INTEGER NOT NULL, widget_id TEXT NOT NULL, " +
                    "PRIMARY KEY (layout_id, slot_index))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS speaker_notes_scale (" +
                    "widget_size TEXT PRIMARY KEY NOT NULL, font_multiplier REAL NOT NULL)"
            )
            connection = db
        }
    }

    override fun load(): AppSettings {
        val db = openConnection()
        val settings = readAppSettings(db)
        val selectedLayoutId = settings[KeySelectedLayout]?.takeIf { id -> presentationLayouts.any { it.id == id } }
        val laser = LaserSettings(
            color = enumByName<FlashlightColor>(settings[KeyLaserColor]) ?: FlashlightColor.RED,
            dotLevel = settings[KeyLaserDotLevel]?.toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(0f, 1f)
                ?: DefaultDotLevel,
            penColor = enumByName<FlashlightColor>(settings[KeyPenColor]) ?: FlashlightColor.RED,
            penSelected = settings[KeyPenSelected] == "true",
        )
        return AppSettings(
            layout = SavedLayoutSettings(selectedLayoutId, readLayoutSlots(db)),
            laser = laser,
            speakerNotesScale = readSpeakerNotesScales(db),
            hideVolumeNavigationTip = settings[KeyHideVolumeNavigationTip] == "true",
            seenTutorials = Tutorial.entries.filterTo(mutableSetOf()) { settings[tutorialKey(it)] == "true" },
        )
    }

    override fun saveHideVolumeNavigationTip(hidden: Boolean) {
        upsertSetting(openConnection(), KeyHideVolumeNavigationTip, hidden.toString())
    }

    override fun saveTutorialSeen(tutorial: Tutorial, seen: Boolean) {
        upsertSetting(openConnection(), tutorialKey(tutorial), seen.toString())
    }

    override fun saveSelectedLayout(layoutId: String?) {
        val db = openConnection()
        if (layoutId == null) {
            db.prepare("DELETE FROM app_settings WHERE key = ?").use { stmt ->
                stmt.bindText(1, KeySelectedLayout)
                stmt.step()
            }
        } else {
            upsertSetting(db, KeySelectedLayout, layoutId)
        }
    }

    override fun saveSlotAssignment(layoutId: String, slotIndex: Int, widgetId: String?) {
        val db = openConnection()
        if (widgetId == null) {
            db.prepare("DELETE FROM layout_slots WHERE layout_id = ? AND slot_index = ?").use { stmt ->
                stmt.bindText(1, layoutId)
                stmt.bindLong(2, slotIndex.toLong())
                stmt.step()
            }
        } else {
            db.prepare("INSERT OR REPLACE INTO layout_slots (layout_id, slot_index, widget_id) VALUES (?, ?, ?)")
                .use { stmt ->
                    stmt.bindText(1, layoutId)
                    stmt.bindLong(2, slotIndex.toLong())
                    stmt.bindText(3, widgetId)
                    stmt.step()
                }
        }
    }

    override fun clearLayoutSlots(layoutId: String) {
        val db = openConnection()
        db.prepare("DELETE FROM layout_slots WHERE layout_id = ?").use { stmt ->
            stmt.bindText(1, layoutId)
            stmt.step()
        }
    }

    override fun saveLaserSettings(laser: LaserSettings) {
        val db = openConnection()
        db.inTransaction {
            upsertSetting(db, KeyLaserColor, laser.color.name)
            upsertSetting(db, KeyLaserDotLevel, laser.dotLevel.coerceIn(0f, 1f).toString())
            upsertSetting(db, KeyPenColor, laser.penColor.name)
            upsertSetting(db, KeyPenSelected, laser.penSelected.toString())
        }
    }

    override fun saveSpeakerNotesScale(size: WidgetSize, multiplier: Float) {
        val db = openConnection()
        val clamped = multiplier.coerceIn(MinSpeakerNotesScale, MaxSpeakerNotesScale)
        db.prepare("INSERT OR REPLACE INTO speaker_notes_scale (widget_size, font_multiplier) VALUES (?, ?)")
            .use { stmt ->
                stmt.bindText(1, size.name)
                stmt.bindDouble(2, clamped.toDouble())
                stmt.step()
            }
    }

    override fun close() {
        try {
            connection?.close()
        } catch (error: Exception) {
            println("PresenterPal settings close failed: ${error.message ?: error}")
        } finally {
            connection = null
        }
    }

    private fun readAppSettings(db: SQLiteConnection): Map<String, String> = buildMap {
        db.prepare("SELECT key, value FROM app_settings").use { stmt ->
            while (stmt.step()) put(stmt.getText(0), stmt.getText(1))
        }
    }

    private fun readLayoutSlots(db: SQLiteConnection): Map<String, List<String?>> {
        val layoutsById = presentationLayouts.associateBy { it.id }
        val raw = mutableMapOf<String, MutableList<String?>>()
        db.prepare("SELECT layout_id, slot_index, widget_id FROM layout_slots").use { stmt ->
            while (stmt.step()) {
                val layoutId = stmt.getText(0)
                val layout = layoutsById[layoutId] ?: continue
                val slotIndex = stmt.getLong(1).toInt()
                if (slotIndex !in layout.slots.indices) continue
                val widgetId = stmt.getText(2)
                val slotSize = layout.slots[slotIndex].widgetSize
                if (allWidgets.none { it.id == widgetId && slotSize in it.supportedSizes }) continue
                val slots = raw.getOrPut(layoutId) { MutableList(layout.slots.size) { null } }
                slots[slotIndex] = widgetId
            }
        }
        return raw
    }

    private fun readSpeakerNotesScales(db: SQLiteConnection): Map<WidgetSize, Float> = buildMap {
        db.prepare("SELECT widget_size, font_multiplier FROM speaker_notes_scale").use { stmt ->
            while (stmt.step()) {
                val size = enumByName<WidgetSize>(stmt.getText(0)) ?: continue
                val multiplier = stmt.getDouble(1).toFloat()
                if (multiplier.isFinite()) put(size, multiplier.coerceIn(MinSpeakerNotesScale, MaxSpeakerNotesScale))
            }
        }
    }

    private fun upsertSetting(db: SQLiteConnection, key: String, value: String) {
        db.prepare("INSERT OR REPLACE INTO app_settings (key, value) VALUES (?, ?)").use { stmt ->
            stmt.bindText(1, key)
            stmt.bindText(2, value)
            stmt.step()
        }
    }

    private inline fun SQLiteConnection.inTransaction(block: () -> Unit) {
        execSQL("BEGIN IMMEDIATE")
        try {
            block()
            execSQL("COMMIT")
        } catch (error: Throwable) {
            runCatching { execSQL("ROLLBACK") }
            throw error
        }
    }

    private inline fun <reified T : Enum<T>> enumByName(value: String?): T? =
        value?.let { name -> enumValues<T>().find { it.name == name } }
}
