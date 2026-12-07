package app.loadout.install

import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import app.loadout.MainActivity
import app.loadout.data.Catalog
import app.loadout.debug.DebugLink
import app.loadout.storage.CoreNeed
import app.loadout.storage.Cores
import app.loadout.storage.EsdePick
import java.io.File
import java.util.zip.ZipInputStream

/** Downloads the RetroArch cores a setup needs and puts them into RetroArch. Runs off the main thread. */
object CoreInstall {
    /** The package of the RetroArch installed here, or null. */
    private fun retroArch(context: Context, catalog: Catalog): String? {
        val emulator = catalog.installable.firstOrNull { it.name == "RetroArch" } ?: return null
        return InstallManager.findInstalled(context, emulator)?.packageId
    }

    /** Whether this RetroArch has the screen that takes a core in. A later version may drop it. */
    private fun takesCores(context: Context, pkg: String): Boolean = try {
        val info = context.packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
        info.activities?.any { it.name == Cores.SIDELOAD && it.exported } == true
    } catch (_: Exception) {
        false
    }

    /** Pulls the one core file out of the zip libretro publishes it in. */
    private fun unzip(zip: File, name: String, target: File) {
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                // Only the file asked for is taken, by its bare name, wherever the zip says it lives.
                if (!entry.isDirectory && entry.name.substringAfterLast('/') == name) {
                    target.outputStream().use { input.copyTo(it) }
                    return
                }
            }
        }
        throw IllegalStateException("The download didn't hold $name.")
    }

    /**
     * Installs every core the picks need and returns one line saying how it went.
     * progress is called with a line to show while it works.
     */
    fun run(context: Context, catalog: Catalog, picks: List<EsdePick>, progress: (String) -> Unit): String {
        val pkg = retroArch(context, catalog) ?: return "RetroArch isn't installed. Install it first."
        if (!takesCores(context, pkg)) {
            return "This version of RetroArch can't take cores from another app. Get them in its Online Updater, under Core Downloader."
        }
        val needs = EsdeHookup.cores(context, picks)?.filter { Cores.isCoreFile(it.file) }
            ?: return "Loadout reads which cores you need from ES-DE, and ES-DE isn't set up here yet. Install it, open it once, then try again."
        if (needs.isEmpty()) return "None of your systems is set to use a RetroArch core."
        if (!SettingsHookup.reconnect(context)) {
            return "Installing cores needs wireless debugging. Connect it from the Device screen, then try again."
        }

        val work = File(Environment.getExternalStorageDirectory(), "Loadout/.cores").apply { mkdirs() }
        val staged = mutableListOf<Pair<CoreNeed, File>>()
        val missed = mutableListOf<String>()
        needs.forEachIndexed { index, need ->
            progress("Downloading ${need.label}, ${index + 1} of ${needs.size}…")
            val zip = File(work, need.file + ".zip")
            val core = File(work, need.file)
            try {
                Net.download(Cores.url(need.file), zip) { }
                unzip(zip, need.file, core)
                staged += need to core
            } catch (_: Exception) {
                missed += need.label
            } finally {
                zip.delete()
            }
        }

        var taken = emptyMap<String, Boolean>()
        if (staged.isNotEmpty()) {
            progress("Installing ${staged.size} of them. RetroArch will flash on screen. Leave it alone until Loadout comes back.")
            // RetroArch can always read its own folder, so the cores wait there for it.
            val folder = "/storage/emulated/0/Android/data/$pkg/files/loadout-cores"
            val back = "${context.packageName}/${MainActivity::class.java.name}"
            taken = try {
                Cores.results(DebugLink.run(context, Cores.script(pkg, staged.map { it.second.absolutePath }, folder, back)))
            } catch (_: Throwable) {
                emptyMap()
            }
        }
        staged.forEach { it.second.delete() }
        work.delete()
        val refused = staged.filter { taken[it.first.file] != true }.map { it.first.label }
        return Cores.summary(staged.size - refused.size, refused, missed)
    }
}
