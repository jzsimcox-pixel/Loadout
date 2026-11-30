package app.loadout.install

import android.content.Context
import android.os.Environment
import app.loadout.data.Catalog
import app.loadout.debug.DebugLink
import app.loadout.storage.CfgMerge
import app.loadout.storage.DirectDoor
import app.loadout.storage.FileDoor
import app.loadout.storage.PlannedFile
import app.loadout.storage.RetroArchCfg
import app.loadout.storage.SettingsPlanner
import app.loadout.storage.SettingsRow
import app.loadout.storage.SettingsStatus

sealed interface RetroArchView {
    data object Loading : RetroArchView
    data object NotInstalled : RetroArchView

    /** RetroArch has not written its settings file yet. */
    data object NoFile : RetroArchView

    /** Android keeps RetroArch's folder closed and there is no connection. */
    data object Locked : RetroArchView

    /** text: the settings file as it was read. values: its settings by name. */
    class Ready(val path: String, val text: String, val values: Map<String, String>, val door: FileDoor, val linked: Boolean) : RetroArchView
}

/** Reads RetroArch's settings file and writes single settings back into it. Runs off the main thread. */
object RetroArchHookup {
    fun load(context: Context, catalog: Catalog): RetroArchView {
        val all = catalog.systems.flatMap { listOf(it.emulator) + it.alternates }
        val app = all.filter { AppMatcher.baseName(it.name) == "RetroArch" }.sortedBy { it.name != "RetroArch" }
            .firstNotNullOfOrNull { InstallManager.findInstalled(context, it) } ?: return RetroArchView.NotInstalled
        val folder = "${Environment.getExternalStorageDirectory().path}/Android/data/${app.packageId}/files"
        val path = "$folder/retroarch.cfg"
        var linked = false
        val door: FileDoor = when {
            DirectDoor.isDir(folder) -> DirectDoor
            SettingsHookup.reconnect(context) -> {
                linked = true
                DebugLink.door(context)
            }
            else -> return RetroArchView.Locked
        }
        return try {
            val text = door.read(path) ?: return RetroArchView.NoFile
            RetroArchView.Ready(path, text, RetroArchCfg.read(text), door, linked)
        } catch (_: Exception) {
            if (linked) RetroArchView.NoFile else RetroArchView.Locked
        }
    }

    /**
     * Writes these settings into the file, leaving every other line as it is. The file is
     * backed up before its first edit. False when it changed since it was read, or would not write.
     */
    fun apply(view: RetroArchView.Ready, changes: Map<String, String>): Boolean {
        if (changes.isEmpty()) return true
        val merged = CfgMerge.merge(view.text, RetroArchCfg.patch(changes))
        if (merged.changes.isEmpty()) return true
        val file = PlannedFile(view.path, view.text, merged.text, merged.changes, view.door)
        return SettingsPlanner.apply(listOf(SettingsRow("RetroArch", SettingsStatus.READY, listOf(file)))).isEmpty()
    }
}
