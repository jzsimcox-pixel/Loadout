package app.loadout.install

import android.content.Context
import android.os.Environment
import app.loadout.data.BiosList
import app.loadout.data.Emulator
import app.loadout.data.SystemRecipe
import app.loadout.debug.DebugLink
import app.loadout.storage.BiosDoor
import app.loadout.storage.BiosPick
import app.loadout.storage.BiosPlanner
import app.loadout.storage.BiosRow
import app.loadout.storage.BiosScanner
import app.loadout.storage.BiosStatus
import app.loadout.storage.Placeholders
import app.loadout.storage.Prefs
import app.loadout.storage.StandaloneState
import app.loadout.storage.Storage
import app.loadout.storage.VolumeScan
import java.io.File
import java.io.IOException

sealed interface BiosView {
    data object Loading : BiosView
    data object NoAccess : BiosView
    data object NoList : BiosView

    /**
     * home: the BIOS folder. homeExists: false when Loadout would create it.
     * linked: wireless debugging is connected, so closed folders can be reached.
     */
    data class Ready(val rows: List<BiosRow>, val home: String, val homeExists: Boolean, val linked: Boolean) : BiosView
}

/** Finds the BIOS files on the device and works out where each belongs. Runs off the main thread. */
object BiosHookup {
    /** Reaches the folders Android keeps closed, through the wireless debugging connection. */
    private fun closedDoor(context: Context): BiosDoor {
        val app = context.applicationContext
        return object : BiosDoor {
            override fun isDir(path: String) = DebugLink.isDir(app, path)

            override fun size(path: String): Long? {
                val q = DebugLink.quote(path)
                return DebugLink.run(app, "if [ -f $q ]; then wc -c < $q; else printf N; fi").trim().toLongOrNull()
            }

            override fun list(dir: String): Map<String, Long> {
                val listing = DebugLink.run(
                    app,
                    "cd ${DebugLink.quote(dir)} 2>/dev/null && for f in *; do " +
                        "[ -f \"\$f\" ] && printf '%s\\t%s\\n' \"\$(wc -c < \"\$f\")\" \"\$f\"; done",
                )
                return listing.lines().mapNotNull { line ->
                    val size = line.substringBefore('\t').trim().toLongOrNull() ?: return@mapNotNull null
                    line.substringAfter('\t', "").takeIf { it.isNotEmpty() }?.let { it to size }
                }.toMap()
            }

            override fun copy(source: File, target: String) {
                val q = DebugLink.quote(target)
                val folder = DebugLink.quote(File(target).parent ?: throw IOException("No folder for $target"))
                val result = DebugLink.run(
                    app,
                    "mkdir -p $folder && [ ! -e $q ] && cp ${DebugLink.quote(source.path)} $q && printf OK",
                )
                if (result != "OK") throw IOException("Android wouldn't let the file be copied: ${result.take(200)}")
            }
        }
    }

    fun load(context: Context, picks: List<Pair<SystemRecipe, Emulator>>, volume: VolumeScan?): BiosView {
        if (!Storage.hasAccess()) return BiosView.NoAccess
        val catalog = try {
            BiosList.parse(context.assets.open("bios.json").bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            return BiosView.NoList
        }
        val internal = Environment.getExternalStorageDirectory().path
        val found = BiosScanner.scan(Storage.volumeRoots(context), catalog)
        val beside = volume?.card?.romsRoot?.parentFile ?: volume?.root ?: Environment.getExternalStorageDirectory()
        val home = BiosPlanner.home(found, File(beside, "BIOS"))

        val wanted = picks.filter { (recipe, _) -> catalog.forSystem(recipe.id) != null }
        val plain = wanted.map { (recipe, emulator) ->
            val name = AppMatcher.baseName(emulator.name)
            val installed = InstallManager.findInstalled(context, emulator)
            val template = catalog.forSystem(recipe.id)?.standalone?.get(name)
            BiosPick(
                systemId = recipe.id,
                title = "${recipe.code} · ${recipe.name}",
                emulator = name,
                standaloneDir = if (template != null && installed != null) {
                    Placeholders.fill(template, mapOf("INTERNAL" to internal, "PKG" to installed.packageId))
                } else {
                    null
                },
                chooseInApp = template == null && installed != null && name != "RetroArch",
                fullName = emulator.name,
            )
        }
        // The connection is only opened when a file would otherwise be out of reach.
        var rows = BiosPlanner.plan(plain, catalog, found, home)
        var linked = false
        if (rows.any { it.standalone == StandaloneState.LOCKED } && SettingsHookup.reconnect(context)) {
            linked = true
            rows = BiosPlanner.plan(plain, catalog, found, home, closedDoor(context))
        }

        remember(context, rows, home)
        return BiosView.Ready(rows, home.path, home.isDirectory, linked)
    }

    /**
     * Saves what the settings templates need: the BIOS folder once it holds files, and the
     * BIOS a standalone emulator should use when its folder holds exactly one.
     */
    private fun remember(context: Context, rows: List<BiosRow>, home: File) {
        if (home.isDirectory && rows.any { it.status == BiosStatus.IN_PLACE }) Prefs.saveBiosDir(context, home.path)
        for (row in rows) {
            if (row.standalone == StandaloneState.PLACED || row.standalone == StandaloneState.COPY) {
                Prefs.saveEmulatorBios(context, row.emulator, row.inEmulator.singleOrNull())
            }
        }
    }

    /** Copies the chosen rows' files. Returns the targets that could not be written. */
    fun apply(rows: List<BiosRow>): List<String> = BiosPlanner.apply(rows)
}
