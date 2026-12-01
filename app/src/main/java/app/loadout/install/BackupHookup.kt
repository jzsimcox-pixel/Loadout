package app.loadout.install

import android.content.Context
import android.os.Environment
import app.loadout.data.BackupMap
import app.loadout.data.BackupMaps
import app.loadout.data.BiosList
import app.loadout.data.Catalog
import app.loadout.debug.DebugLink
import app.loadout.storage.BackupEntry
import app.loadout.storage.BackupGroup
import app.loadout.storage.BackupItem
import app.loadout.storage.BackupPlan
import app.loadout.storage.BackupPlanner
import app.loadout.storage.BackupSource
import app.loadout.storage.Backups
import app.loadout.storage.BiosScanner
import app.loadout.storage.DirectTree
import app.loadout.storage.EsdePlanner
import app.loadout.storage.FoundBackup
import app.loadout.storage.FoundBios
import app.loadout.storage.Placeholders
import app.loadout.storage.RestorePlanner
import app.loadout.storage.BackupArchive
import app.loadout.storage.CardFolder
import app.loadout.storage.CardShare
import app.loadout.storage.ZippedBackup
import app.loadout.storage.RestoreRow
import app.loadout.storage.RestoreTarget
import app.loadout.storage.SourceRoot
import app.loadout.storage.Storage
import app.loadout.storage.TreeDoor
import java.io.File
import java.io.IOException

/** A place a backup can be written. */
class BackupPlace(val root: File, val label: String, val removable: Boolean) {
    val free: Long get() = root.usableSpace
}

sealed interface BackupView {
    data object Loading : BackupView
    data object NoAccess : BackupView
    data object NoMap : BackupView

    /**
     * plan: the emulators' files. bios: every BIOS file found, from which the ones a place
     * lacks are chosen. backups: finished backups found on this device and its card.
     */
    class Ready(
        val plan: BackupPlan,
        val bios: List<FoundBios>,
        val places: List<BackupPlace>,
        val backups: List<FoundBackup>,
        val linked: Boolean,
        /** Backups packed into a zip file, found where such a file is usually put. */
        val zips: List<ZippedBackup> = emptyList(),
    ) : BackupView
}

sealed interface RestoreView {
    data object Loading : RestoreView
    class Ready(val backup: FoundBackup, val rows: List<RestoreRow>, val biosFiles: Int, val linked: Boolean) : RestoreView
}

/** Finds what there is to back up, and where a backup's files belong on this device. Runs off the main thread. */
object BackupHookup {
    private val protectedFolder = Regex("^(.*/Android/(?:data|obb)/[^/]+)(/.*)?$")

    /** Reaches the folders Android keeps closed, through the wireless debugging connection. */
    private fun closedDoor(context: Context): TreeDoor {
        val app = context.applicationContext
        fun q(path: String) = DebugLink.quote(path)
        return object : TreeDoor {
            override fun isDir(path: String) = DebugLink.isDir(app, path)

            override fun walk(root: String, skip: Set<String>): Map<String, Long> {
                val listing = DebugLink.run(app, "cd ${q(root)} 2>/dev/null && find . -type f -exec stat -c '%s %n' {} +")
                return listing.lines().mapNotNull { line ->
                    val size = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
                    val path = line.substringAfter(' ', "").removePrefix("./")
                    val parts = path.split('/')
                    when {
                        path.isEmpty() || DirectTree.isLoadoutsOwn(parts.last()) -> null
                        parts.dropLast(1).any { it.lowercase() in skip } -> null
                        else -> path to size
                    }
                }.toMap()
            }

            override fun size(path: String): Long? =
                DebugLink.run(app, "if [ -f ${q(path)} ]; then wc -c < ${q(path)}; else printf N; fi").trim().toLongOrNull()

            override fun md5(path: String): String =
                DebugLink.run(app, "md5sum < ${q(path)}").trim().substringBefore(' ').lowercase()
                    .takeIf { it.length == 32 } ?: throw IOException("Couldn't read $path")

            private fun put(from: String, to: String, clear: String) {
                val part = q(to + DirectTree.PART_SUFFIX)
                val folder = q(File(to).parent ?: throw IOException("No folder for $to"))
                val result = DebugLink.run(
                    app,
                    "mkdir -p $folder && cp ${q(from)} $part && [ \"\$(wc -c < $part)\" = \"\$(wc -c < ${q(from)})\" ] && " +
                        "$clear && mv $part ${q(to)} && printf OK",
                )
                if (result != "OK") {
                    DebugLink.run(app, "rm -f $part")
                    throw IOException("Android wouldn't let the file be copied: ${result.take(200)}")
                }
            }

            override fun copy(from: String, to: String) = put(from, to, "[ ! -e ${q(to)} ]")

            override fun replace(from: String, to: String) {
                val aside = q(to + EsdePlanner.BACKUP_SUFFIX)
                put(from, to, "if [ -e ${q(to)} ]; then if [ -e $aside ]; then rm ${q(to)}; else mv ${q(to)} $aside; fi; fi")
            }
        }
    }

    private fun loadMap(context: Context): BackupMap? =
        try {
            BackupMaps.parse(context.assets.open("backup.json").bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            null
        }

    /** One entry per installed app: "RetroArch (SwanStation)" and plain "RetroArch" are the same app. */
    private fun installedEmulators(context: Context, catalog: Catalog): List<Pair<String, InstalledApp>> {
        val all = catalog.systems.flatMap { listOf(it.emulator) + it.alternates }
        return all.groupBy { AppMatcher.baseName(it.name) }.mapNotNull { (name, candidates) ->
            candidates.sortedBy { it.name != name }.firstNotNullOfOrNull { InstallManager.findInstalled(context, it) }
                ?.let { name to it }
        }.distinctBy { it.second.packageId }
    }

    private fun readText(path: String, link: TreeDoor?, context: Context): String? =
        try {
            File(path).takeIf { it.isFile }?.readText() ?: if (link != null) DebugLink.read(context, path) else null
        } catch (_: Exception) {
            null
        }

    /** What fills the placeholders for one installed emulator. */
    private fun values(context: Context, name: String, app: InstalledApp, link: TreeDoor?): Map<String, String> {
        val internal = Environment.getExternalStorageDirectory().path
        val base = mapOf("INTERNAL" to internal, "PKG" to app.packageId)
        if (name != "RetroArch") return base
        val cfg = readText("$internal/Android/data/${app.packageId}/files/retroarch.cfg", link, context)
        return base + listOfNotNull(
            Backups.retroArchDir(cfg, "savefile_directory", "$internal/RetroArch/saves")?.let { "RETROARCH_SAVES" to it },
            Backups.retroArchDir(cfg, "savestate_directory", "$internal/RetroArch/states")?.let { "RETROARCH_STATES" to it },
        ).toMap()
    }

    /**
     * The door that opens path, or null when there is nothing there. closed is set when the
     * folder may exist but Android keeps it shut and there is no connection.
     */
    private fun doorFor(context: Context, path: String, link: TreeDoor?, closed: () -> Unit): TreeDoor? {
        if (DirectTree.isDir(path)) return DirectTree
        val appFolder = protectedFolder.find(path)?.groupValues?.get(1) ?: return null
        // When Loadout can list the app's folder, a missing folder inside it really is missing.
        // The same goes when it can see other apps' folders and this app has none yet.
        if (DirectTree.isDir(appFolder) || seesAppFolders(context, appFolder)) return null
        if (link == null) {
            closed()
            return null
        }
        return try {
            link.takeIf { it.isDir(path) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * True when this device shows Loadout the folders of other apps. Then an app with no
     * folder simply has not been opened yet, rather than being kept closed by Android.
     */
    private fun seesAppFolders(context: Context, appFolder: String): Boolean {
        val all = File(appFolder).parentFile?.list() ?: return false
        return all.any { it != context.packageName }
    }

    private fun sources(context: Context, map: BackupMap, emulators: List<Pair<String, InstalledApp>>, link: TreeDoor?): List<BackupSource> {
        val internal = Environment.getExternalStorageDirectory().path
        val volumes = Storage.volumeRoots(context)
        return emulators.map { (name, app) ->
            val fill = values(context, name, app, link)
            var locked = false
            val roots = map.rootsFor(name).flatMap { spec ->
                val paths = if (spec.find.isNotEmpty()) {
                    Backups.findAllMarked(volumes, spec.find).map { if (spec.path.isEmpty()) it.path else File(it, spec.path).path }
                } else {
                    listOfNotNull(Placeholders.fill(spec.path, fill).takeUnless { Placeholders.unresolved(it) })
                }
                paths.mapNotNull { path ->
                    doorFor(context, path, link) { locked = true }
                        ?.let { SourceRoot(path, Backups.templated(path, internal, app.packageId), spec, it) }
                }
            }
            BackupSource(name, roots, locked, map.emulators[name]?.note.orEmpty())
        }
    }

    fun load(context: Context, catalog: Catalog): BackupView {
        if (!Storage.hasAccess()) return BackupView.NoAccess
        val map = loadMap(context) ?: return BackupView.NoMap
        val emulators = installedEmulators(context, catalog)
        // The connection is only opened when a folder would otherwise be out of reach.
        var linked = false
        var found = sources(context, map, emulators, null)
        if (found.any { it.locked } && SettingsHookup.reconnect(context)) {
            linked = true
            found = sources(context, map, emulators, closedDoor(context))
        }
        val volumes = Storage.volumeRoots(context)
        val bios = try {
            val list = BiosList.parse(context.assets.open("bios.json").bufferedReader().use { it.readText() })
            BiosScanner.scan(volumes, list)
        } catch (_: Exception) {
            emptyList()
        }
        return BackupView.Ready(BackupPlanner.plan(found, map), bios, places(context), Backups.find(volumes), linked, zips(context))
    }

    /** Zipped backups in each volume's Download folder, its Loadout folders and its top folder. */
    fun zips(context: Context): List<ZippedBackup> =
        BackupArchive.find(
            Storage.volumeRoots(context).flatMap { listOf(File(it, "Download"), File(it, "Loadout"), File(it, Backups.FOLDER), it) },
        )

    /**
     * Where each of the PS2 emulators that share a card format keeps its memory cards. Null
     * unless at least two of them are installed and have made their folders.
     */
    fun cardFolders(context: Context, catalog: Catalog): List<CardFolder>? {
        if (!Storage.hasAccess()) return null
        val map = loadMap(context) ?: return null
        val emulators = installedEmulators(context, catalog).filter { it.first in CardShare.family }
        if (emulators.size < 2) return null
        var found = sources(context, map, emulators, null)
        if (found.any { it.locked } && SettingsHookup.reconnect(context)) found = sources(context, map, emulators, closedDoor(context))
        val folders = found.mapNotNull { source ->
            val places = source.roots.map { CardFolder(source.emulator, "${it.path}/${CardShare.FOLDER}", it.door) }
            // An emulator that has kept cards in more than one place is using the one that holds some.
            places.firstOrNull { CardShare.cards(it).isNotEmpty() } ?: places.firstOrNull()
        }
        return folders.takeIf { it.size >= 2 }
    }

    /** The places a backup can be kept: the card and this handheld. */
    fun backupPlaces(context: Context): List<BackupPlace> = places(context)

    /** The card first when there is one, since a backup is usually made to move it. */
    private fun places(context: Context): List<BackupPlace> {
        val internal = Environment.getExternalStorageDirectory()
        val cards = Storage.volumeRoots(context).filter { it.path != internal.path }
        return cards.map { BackupPlace(it, "SD card", true) } + BackupPlace(internal, "This handheld", false)
    }

    /** The files a backup to place would hold, without the kinds and parts the user left out. */
    fun items(view: BackupView.Ready, place: BackupPlace, offKinds: Set<String>, offParts: Set<String>): List<BackupItem> =
        BackupPlanner.chosen(groups(view, place), offKinds, offParts)

    fun groups(view: BackupView.Ready, place: BackupPlace): List<BackupGroup> =
        (view.plan.groups + listOfNotNull(BackupPlanner.bios(view.bios, place.root))).sortedBy { it.kind.ordinal }

    // ---------------------------------------------------------------- restore

    fun loadRestore(context: Context, catalog: Catalog, backup: FoundBackup): RestoreView {
        val all = catalog.systems.flatMap { listOf(it.emulator) + it.alternates }
        val internal = Environment.getExternalStorageDirectory().path
        val volumes = Storage.volumeRoots(context)
        val installed = HashMap<String, InstalledApp?>()
        fun appFor(name: String): InstalledApp? = installed.getOrPut(name) {
            all.filter { AppMatcher.baseName(it.name) == name }.sortedBy { it.name != name }
                .firstNotNullOfOrNull { InstallManager.findInstalled(context, it) }
        }

        fun locate(entry: BackupEntry, link: TreeDoor?): RestoreTarget {
            val app = appFor(entry.emulator) ?: return RestoreTarget.NotInstalled
            val filled = Placeholders.fill(entry.root, mapOf("INTERNAL" to internal, "PKG" to app.packageId))
            // An emulator whose folder the user chose: its files go back where they were when
            // that folder is here too (a card that moved with them), or else to the folder
            // found by its marker, or failing both to where they were.
            val marked = entry.find.takeIf { it.isNotEmpty() && !DirectTree.isDir(filled) }
                ?.let { Backups.findMarked(volumes, it) }
                ?.let { if (entry.inside.isEmpty()) it.path else File(it, entry.inside).path }
            val path = marked ?: filled
            if (path.isEmpty() || Placeholders.unresolved(path)) return RestoreTarget.NoFolder
            val appFolder = protectedFolder.find(path)?.groupValues?.get(1)
            if (appFolder == null) {
                // An ordinary folder. Loadout may create it, as long as its volume is here.
                return if (volumes.any { path == it.path || path.startsWith(it.path + "/") }) {
                    RestoreTarget.At(path, DirectTree)
                } else {
                    RestoreTarget.NoVolume
                }
            }
            // An emulator's own folder is only written once the emulator has made it.
            val home = "$appFolder/files"
            return when {
                DirectTree.isDir(home) -> RestoreTarget.At(path, DirectTree)
                DirectTree.isDir(appFolder) || seesAppFolders(context, appFolder) -> RestoreTarget.NoFolder
                link == null -> RestoreTarget.Locked
                else -> try {
                    if (link.isDir(home)) RestoreTarget.At(path, link) else RestoreTarget.NoFolder
                } catch (_: Exception) {
                    RestoreTarget.Locked
                }
            }
        }

        var linked = false
        var link: TreeDoor? = null
        val needsLink = backup.manifest.entries.any { locate(it, null) == RestoreTarget.Locked }
        if (needsLink && SettingsHookup.reconnect(context)) {
            linked = true
            link = closedDoor(context)
        }
        val rows = RestorePlanner.plan(backup) { locate(it, link) }
        val bios = backup.manifest.entries.filter { it.kind == "bios" }.sumOf { it.files }
        return RestoreView.Ready(backup, rows, bios, linked)
    }
}
