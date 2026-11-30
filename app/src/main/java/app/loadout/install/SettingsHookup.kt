package app.loadout.install

import android.content.Context
import android.os.Build
import android.os.Environment
import android.view.WindowManager
import app.loadout.data.Catalog
import app.loadout.data.Templates
import app.loadout.debug.DebugLink
import app.loadout.debug.LinkResult
import app.loadout.device.DeviceInfo
import app.loadout.storage.Prefs
import app.loadout.storage.ResolutionFit
import app.loadout.storage.SettingsPlanner
import app.loadout.storage.TemplateOptions
import app.loadout.storage.SettingsRow
import app.loadout.storage.SettingsStatus
import java.io.File

sealed interface SettingsView {
    data object Loading : SettingsView
    data object NoTemplates : SettingsView

    /**
     * tunedOn: the device the settings came from, when it is not this one.
     * linked: wireless debugging is connected, so closed folders can be reached.
     */
    data class Ready(val rows: List<SettingsRow>, val tunedOn: String?, val linked: Boolean) : SettingsView
}

/** Compares Loadout's tuned settings with each installed emulator. Runs off the main thread. */
object SettingsHookup {
    private const val FOLDER = "templates"

    private fun asset(context: Context, path: String): String? =
        try {
            context.assets.open("$FOLDER/$path").bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        }

    /** The short side of the built-in screen, in pixels. */
    private fun screenHeight(context: Context): Int {
        val metrics = context.resources.displayMetrics
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            if (bounds != null) return minOf(bounds.width(), bounds.height())
        }
        return minOf(metrics.widthPixels, metrics.heightPixels)
    }

    fun load(context: Context, catalog: Catalog, device: DeviceInfo): SettingsView {
        val manifest = try {
            Templates.parse(asset(context, "templates.json") ?: return SettingsView.NoTemplates)
        } catch (_: Exception) {
            return SettingsView.NoTemplates
        }
        val internal = Environment.getExternalStorageDirectory().path
        val factor = if (manifest.tunedHeight > 0) screenHeight(context).toDouble() / manifest.tunedHeight else 1.0
        val shader = Prefs.loadOption(context, "shader") == "on"
        val hotkeys = Prefs.loadOption(context, "hotkeys") != "off"
        val extras = if (shader) setOf("shader") else emptySet()
        val closedDoor = if (reconnect(context)) DebugLink.door(context) else null
        val emulators = catalog.systems.flatMap { listOf(it.emulator) + it.alternates }

        val rows = manifest.emulators.map { (name, templates) ->
            // "RetroArch (SwanStation)" and plain "RetroArch" are the same installed app.
            val candidates = emulators.filter { AppMatcher.baseName(it.name) == name }.sortedBy { it.name != name }
            val installed = candidates.firstNotNullOfOrNull { InstallManager.findInstalled(context, it) }
            if (installed == null) {
                SettingsRow(name, SettingsStatus.NOT_INSTALLED)
            } else {
                // The BIOS values are only known once the BIOS screen has found the files.
                val values = mapOf(
                    "INTERNAL" to internal,
                    "PKG" to installed.packageId,
                    "RETROARCH_DIR" to File(internal, "RetroArch").path,
                    "RETROARCH_DATA" to "/data/user/0/${installed.packageId}",
                ) + listOfNotNull(
                    Prefs.loadBiosDir(context)?.let { "BIOS_DIR" to it },
                    Prefs.loadEmulatorBios(context, name)?.let { "PS2_BIOS_FILE" to it },
                )
                // On a screen of another height, the resolution settings are scaled to match it.
                SettingsPlanner.plan(name, templates, values, closedDoor, extras) { path ->
                    val names = templates.resolution.filter { it.file == path }.map { it.key.substringAfterLast('/') }
                    asset(context, path)?.let { text ->
                        var fitted = ResolutionFit.apply(text, names, factor, keepPoint = path.endsWith(".json"))
                        // With hotkeys off, the emulator keeps whichever hotkeys it already has.
                        if (!hotkeys) fitted = TemplateOptions.drop(fitted, templates.hotkeys.filter { it.file == path }.map { it.key })
                        if (shader) {
                            for (change in templates.shaderOn.filter { it.file == path }) {
                                fitted = TemplateOptions.set(fitted, change.key, change.value)
                            }
                        }
                        fitted
                    }
                }
            }
        }
        val tunedOn = manifest.profileName.takeIf { it.isNotBlank() && manifest.profile != device.profileId }
        return SettingsView.Ready(rows, tunedOn, closedDoor != null)
    }

    /**
     * True when wireless debugging is connected. A device that was paired before is
     * reconnected quietly; one that never was is left for the setup guide.
     */
    fun reconnect(context: Context): Boolean {
        if (DebugLink.isConnected(context)) return true
        if (!DebugLink.wasPaired(context) || !DebugLink.onWifi(context)) return false
        val reachable = DebugLink.wirelessDebuggingOn(context) != false || DebugLink.canToggleWireless(context)
        return reachable && DebugLink.connect(context, 6000) == LinkResult.Ready
    }

    /** Writes the chosen rows. Returns the paths that could not be written. */
    fun apply(rows: List<SettingsRow>): List<String> = SettingsPlanner.apply(rows)
}
