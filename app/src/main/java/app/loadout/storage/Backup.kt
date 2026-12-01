package app.loadout.storage

import app.loadout.data.BackupMap
import app.loadout.data.BackupRoot
import app.loadout.data.BackupRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** The kinds of thing a backup holds. id is the name used in files; title is shown to the user. */
enum class BackupKind(val id: String, val title: String) {
    SAVES("saves", "Memory cards and saves"),
    STATES("states", "Save states"),
    BIOS("bios", "BIOS, keys and firmware"),
    SETTINGS("settings", "Settings"),
    OTHER("other", "Other emulator data"),
    ;

    companion object {
        fun of(id: String): BackupKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A way of reaching whole folders. Loadout reads and writes most folders itself; the folders
 * Android keeps closed are reached through the wireless debugging connection instead.
 */
interface TreeDoor {
    fun isDir(path: String): Boolean

    /** Every file under root, as its path inside root (with forward slashes) and its size. */
    fun walk(root: String, skip: Set<String>): Map<String, Long>

    /** The file's size, or null when there is no such file. */
    fun size(path: String): Long?

    fun md5(path: String): String

    /** Copies a file to a place that holds nothing yet. Throws rather than replace anything. */
    fun copy(from: String, to: String)

    /** Puts a copy in place of an existing file, keeping that file's first original beside it. */
    fun replace(from: String, to: String)
}

/** Plain file access, for everything outside Android's closed folders. */
object DirectTree : TreeDoor {
    /** A copy still being written. It only takes its real name once it is complete. */
    const val PART_SUFFIX = ".loadout-part"
    private const val MAX_DEPTH = 16

    /** Files Loadout made beside the real ones, which are never treated as an emulator's own. */
    fun isLoadoutsOwn(name: String): Boolean =
        name.endsWith(PART_SUFFIX) || name.endsWith(EsdePlanner.BACKUP_SUFFIX)

    override fun isDir(path: String): Boolean = File(path).let { it.isDirectory && it.list() != null }

    override fun walk(root: String, skip: Set<String>): Map<String, Long> {
        val found = LinkedHashMap<String, Long>()
        fun visit(dir: File, prefix: String, depth: Int) {
            for (child in dir.listFiles().orEmpty().sortedBy { it.name }) {
                if (child.isDirectory) {
                    if (depth < MAX_DEPTH && child.name.lowercase() !in skip) visit(child, prefix + child.name + "/", depth + 1)
                } else if (child.isFile && !isLoadoutsOwn(child.name)) {
                    found[prefix + child.name] = child.length()
                }
            }
        }
        visit(File(root), "", 0)
        return found
    }

    override fun size(path: String): Long? = File(path).takeIf { it.isFile }?.length()

    override fun md5(path: String): String = BiosScanner.md5(File(path))

    /** Writes the copy under a temporary name, so a copy that was cut short never looks finished. */
    private fun stage(from: String, to: String): File {
        val source = File(from)
        val part = File(to + PART_SUFFIX)
        part.parentFile?.mkdirs()
        part.delete()
        try {
            source.copyTo(part, overwrite = true)
            if (part.length() != source.length()) throw IOException("Copying ${source.name} was cut short.")
        } catch (e: Exception) {
            part.delete()
            throw e
        }
        part.setLastModified(source.lastModified())
        return part
    }

    override fun copy(from: String, to: String) {
        val target = File(to)
        if (target.exists()) throw IOException("${target.name} is already there.")
        val part = stage(from, to)
        if (target.exists() || !part.renameTo(target)) {
            part.delete()
            throw IOException("Couldn't put ${target.name} in place.")
        }
    }

    override fun replace(from: String, to: String) {
        val target = File(to)
        val part = stage(from, to)
        val aside = File(to + EsdePlanner.BACKUP_SUFFIX)
        val cleared = when {
            !target.exists() -> true
            !aside.exists() -> target.renameTo(aside)
            else -> target.delete()
        }
        if (!cleared || !part.renameTo(target)) {
            part.delete()
            throw IOException("Couldn't replace ${target.name}.")
        }
    }
}

/** Sorts file paths into kinds with one set of rules. */
class BackupSorter(rules: BackupRules) {
    private fun compile(patterns: List<String>) = patterns.map { Regex(it, RegexOption.IGNORE_CASE) }

    private val states = compile(rules.states)
    private val saves = compile(rules.saves)
    private val settings = compile(rules.settings)

    /** A save state can sit inside a saves folder, so states are looked for first. */
    fun kind(path: String): BackupKind? = when {
        states.any { it.containsMatchIn(path) } -> BackupKind.STATES
        saves.any { it.containsMatchIn(path) } -> BackupKind.SAVES
        settings.any { it.containsMatchIn(path) } -> BackupKind.SETTINGS
        else -> null
    }
}

/**
 * A folder to look in, filled in for this device. template is the same path with its
 * placeholders, which is what a backup records so another device can find its own folder.
 */
class SourceRoot(val path: String, val template: String, val spec: BackupRoot, val door: TreeDoor)

/** One installed emulator. locked: Android keeps a folder of its closed and there is no connection. */
class BackupSource(val emulator: String, val roots: List<SourceRoot>, val locked: Boolean = false, val note: String = "")

/** One file to back up. folder is where its root goes inside the backup; path is the file inside that. */
class BackupItem(
    val emulator: String,
    val kind: BackupKind,
    val folder: String,
    val root: String,
    val find: String,
    /** With find: the folder used inside the one the marker found. */
    val inside: String,
    val source: String,
    val path: String,
    val size: Long,
    val door: TreeDoor,
) {
    /** What the user picks this file by: its emulator, or for a BIOS file its own name. */
    val part: String get() = if (kind == BackupKind.BIOS) File(source).name else emulator
}

/** One pickable slice of a group: an emulator's files of that kind, or a single BIOS file. */
class BackupPart(val name: String, val files: Int, val bytes: Long)

/** Everything of one kind, across the emulators that have any. */
class BackupGroup(val kind: BackupKind, val emulators: List<String>, val items: List<BackupItem>) {
    val bytes: Long get() = items.sumOf { it.size }

    /** The group's parts, biggest first, so the heavy ones stand out. */
    val parts: List<BackupPart>
        get() = items.groupBy { it.part }
            .map { (name, files) -> BackupPart(name, files.size, files.sumOf { it.size }) }
            .sortedByDescending { it.bytes }
}

/**
 * nothing: installed emulators in whose folders nothing was found. locked: emulators with a
 * folder Loadout could not open. notes: things worth saying about how an emulator keeps its saves.
 */
class BackupPlan(
    val groups: List<BackupGroup>,
    val nothing: List<String> = emptyList(),
    val locked: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
)

@Serializable
data class BackupEntry(
    val emulator: String,
    val kind: String,
    /** The folder inside the backup that holds these files. */
    val folder: String,
    /** Where the files came from, with placeholders for the parts that differ between devices. */
    val root: String = "",
    /** The marker that found the emulator's folder, for one the user places themselves. */
    val find: String = "",
    /** With find: the folder used inside the one the marker found. */
    val inside: String = "",
    val files: Int = 0,
    val bytes: Long = 0,
)

/** What a backup holds and which device it came from. It names nothing else about its owner. */
@Serializable
data class BackupManifest(
    val version: Int = 1,
    val device: String,
    val profile: String,
    val savedOn: String,
    val entries: List<BackupEntry> = emptyList(),
)

class FoundBackup(val dir: File, val manifest: BackupManifest)

/** Reads, finds and names backups. A backup is a folder inside "Loadout/Backup" with a manifest. */
object Backups {
    const val FOLDER = "Loadout/Backup"
    const val MANIFEST = "manifest.json"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val unsafe = Regex("[^A-Za-z0-9 ._-]")

    fun safeName(text: String): String = text.replace(unsafe, "_").trim().ifBlank { "backup" }

    private val systemError = Regex("\\bE[A-Z]{3,}\\s*\\(([^)]+)\\)")

    /**
     * Why a copy failed, in the fewest words. Android names the cause in brackets after a
     * code, as in "open failed: EINVAL (Invalid argument)", and that part is what is kept.
     */
    fun why(error: Throwable): String {
        val text = error.message.orEmpty()
        systemError.find(text)?.let { return it.groupValues[1] }
        return text.substringAfterLast(": ").ifBlank { error.javaClass.simpleName }.take(80)
    }

    /** A few files by name, for a message: up to five, or the first four and how many more. */
    fun names(paths: Collection<String>): String {
        val names = paths.map { it.replace('\\', '/').substringAfterLast('/') }
        return if (names.size <= 5) names.joinToString(", ") else names.take(4).joinToString(", ") + " and ${names.size - 4} more"
    }

    /** A folder name not yet in use, so an earlier backup is never written over. */
    fun freshDir(volume: File, profile: String, date: String): File = freeDir(File(volume, FOLDER), "$profile $date")

    /** name inside home, or that name with a number after it when it is taken. */
    fun freeDir(home: File, wanted: String): File {
        val name = safeName(wanted)
        var dir = File(home, name)
        var count = 2
        while (dir.exists()) {
            dir = File(home, "$name ($count)")
            count += 1
        }
        return dir
    }

    fun parse(text: String): BackupManifest = json.decodeFromString(BackupManifest.serializer(), text)

    fun write(dir: File, manifest: BackupManifest) {
        dir.mkdirs()
        File(dir, MANIFEST).writeText(json.encodeToString(BackupManifest.serializer(), manifest) + "\n")
    }

    /** Every finished backup on these volumes, newest first. A folder without a readable manifest is skipped. */
    fun find(volumes: List<File>): List<FoundBackup> =
        volumes.flatMap { File(it, FOLDER).listFiles().orEmpty().filter(File::isDirectory) }
            .mapNotNull { dir ->
                try {
                    FoundBackup(dir, json.decodeFromString(BackupManifest.serializer(), File(dir, MANIFEST).readText()))
                } catch (_: Exception) {
                    null
                }
            }
            .sortedWith(compareByDescending<FoundBackup> { it.manifest.savedOn }.thenByDescending { it.dir.name })

    /** Swaps the parts of a path that differ between devices for placeholders. */
    fun templated(path: String, internal: String, packageId: String?): String {
        var text = path
        if (packageId != null) text = text.replace("/Android/data/$packageId", "/Android/data/{{PKG}}")
        if (text == internal || text.startsWith("$internal/")) text = "{{INTERNAL}}" + text.removePrefix(internal)
        return text
    }

    /**
     * The folder RetroArch was told to use for a kind of file, read from its settings.
     * fallback is used when the setting is missing. Null means RetroArch keeps those files
     * beside the games, so there is no folder of its own to copy.
     */
    fun retroArchDir(cfg: String?, key: String, fallback: String): String? {
        val line = Regex("^\\s*" + Regex.escape(key) + "\\s*=\\s*\"?([^\"]*)\"?\\s*$")
        val value = cfg?.lineSequence()?.firstNotNullOfOrNull { line.find(it)?.groupValues?.get(1) }?.trim()
        return when {
            value.isNullOrEmpty() -> fallback
            value.startsWith("/") -> value.trimEnd('/')
            else -> null
        }
    }

    private val notSearched = setOf("android", "loadout", "roms", "dcim", "pictures", "movies", "music", "lost.dir")

    /**
     * Looks for the folder that holds marker, among the volumes themselves and the folders in
     * their top two levels. Used for an emulator whose folder the user chose themselves.
     */
    fun findMarked(volumes: List<File>, marker: String): File? = findAllMarked(volumes, marker).firstOrNull()

    /** Every folder that holds marker, in the order the volumes were given. */
    fun findAllMarked(volumes: List<File>, marker: String): List<File> {
        fun candidates(dir: File): List<File> =
            dir.listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") && it.name.lowercase() !in notSearched }
                .sortedBy { it.name.lowercase() }
        return volumes.flatMap { volume ->
            val first = candidates(volume)
            (listOf(volume) + first + first.flatMap(::candidates)).filter { File(it, marker).exists() }
        }
    }
}

/** Works out what a backup would hold, and writes it. No Android code here. */
object BackupPlanner {
    /** A settings file is small. A bigger file in a settings folder is something else. */
    private const val MAX_SETTINGS_BYTES = 5L * 1024 * 1024

    /** The kind of one file, or null when its folder's rules leave it out. */
    private fun kindOf(path: String, size: Long, spec: BackupRoot, own: BackupSorter?, general: BackupSorter): BackupKind? {
        BackupKind.of(spec.kind)?.let { return it }
        var found = own?.kind(path) ?: if (own == null || spec.alsoGeneral) general.kind(path) else null
        if (found == BackupKind.SETTINGS && size > MAX_SETTINGS_BYTES) found = null
        return found ?: BackupKind.OTHER.takeIf { spec.rest }
    }

    /** The name a part is remembered by when the user leaves it out. */
    fun partKey(kind: BackupKind, part: String): String = "${kind.id}/$part"

    /** The files left once whole kinds, and single parts of the others, are taken out. */
    fun chosen(groups: List<BackupGroup>, offKinds: Set<String>, offParts: Set<String>): List<BackupItem> =
        groups.filterNot { it.kind.id in offKinds }
            .flatMap { group -> group.items.filterNot { partKey(group.kind, it.part) in offParts } }

    /** Reads every source's folders and sorts what is in them. Nothing is written. */
    fun plan(sources: List<BackupSource>, map: BackupMap): BackupPlan {
        val general = BackupSorter(map.general)
        val skip = map.skip.map { it.lowercase() }.toSet()
        val items = ArrayList<BackupItem>()
        val nothing = ArrayList<String>()
        for (source in sources) {
            val before = items.size
            val seen = HashSet<String>()
            source.roots.forEachIndexed { index, root ->
                val own = root.spec.rules?.let(::BackupSorter)
                val files = try {
                    root.door.walk(root.path, skip)
                } catch (_: Exception) {
                    emptyMap()
                }
                for ((path, size) in files) {
                    // Two roots can overlap. A file is only taken once.
                    val full = root.path.trimEnd('/') + "/" + path
                    if (!seen.add(full)) continue
                    val kind = kindOf(path, size, root.spec, own, general) ?: continue
                    items += BackupItem(
                        emulator = source.emulator,
                        kind = kind,
                        folder = "${Backups.safeName(source.emulator)}/${kind.id}/$index",
                        root = root.template,
                        find = root.spec.find,
                        inside = if (root.spec.find.isEmpty()) "" else root.spec.path,
                        source = full,
                        path = path,
                        size = size,
                        door = root.door,
                    )
                }
            }
            if (items.size == before && !source.locked) nothing += source.emulator
        }
        val groups = BackupKind.entries.mapNotNull { kind ->
            val mine = items.filter { it.kind == kind }
            if (mine.isEmpty()) null else BackupGroup(kind, mine.map { it.emulator }.distinct(), mine)
        }
        val used = items.map { it.emulator }.toSet()
        return BackupPlan(
            groups = groups,
            nothing = nothing,
            locked = sources.filter { it.locked }.map { it.emulator },
            notes = sources.filter { it.note.isNotBlank() && (it.emulator in used || it.emulator in nothing) }.map { it.note },
        )
    }

    /**
     * The BIOS files, keys and firmware worth adding to a backup on volume: every different one
     * that is not on that volume already. Copies kept inside an earlier backup are not counted.
     */
    fun bios(found: List<FoundBios>, volume: File): BackupGroup? {
        val prefix = volume.path.trimEnd('/') + "/"
        // Two files are the same when they have the same name and length: a newer prod.keys
        // is not passed over because an older one is already there.
        fun identity(bios: FoundBios) = Triple(bios.set.system, bios.key, bios.file.length())
        val elsewhere = found.filterNot { it.file.path.startsWith(prefix) || "/${Backups.FOLDER}/" in it.file.path }
        val onVolume = found.filter { it.file.path.startsWith(prefix) }.map(::identity).toSet()
        val items = elsewhere
            .filterNot { identity(it) in onVolume }
            .distinctBy(::identity)
            .map { bios ->
                BackupItem(
                    emulator = "BIOS",
                    kind = BackupKind.BIOS,
                    folder = "BIOS",
                    root = "",
                    find = "",
                    inside = "",
                    source = bios.file.path,
                    // The name Loadout knows the file by, which no other file in the set shares.
                    path = "${bios.set.system}/${bios.entry?.name ?: bios.file.name}",
                    size = bios.file.length(),
                    door = DirectTree,
                )
            }
        return if (items.isEmpty()) null else BackupGroup(BackupKind.BIOS, items.map { File(it.source).name }, items)
    }

    /**
     * Copies the items into dir and writes the manifest last, so a backup that was interrupted
     * is never offered for restoring. Returns the sources that could not be copied; reasons,
     * when given, is filled with why for each.
     */
    fun run(
        items: List<BackupItem>,
        dir: File,
        device: String,
        profile: String,
        savedOn: String,
        progress: (Int) -> Unit = {},
        reasons: MutableMap<String, String>? = null,
    ): List<String> {
        val failed = ArrayList<String>()
        val done = ArrayList<BackupItem>()
        items.forEachIndexed { index, item ->
            try {
                item.door.copy(item.source, File(dir, "${item.folder}/${item.path}").path)
                done += item
            } catch (error: Exception) {
                failed += item.source
                reasons?.put(item.source, Backups.why(error))
            }
            progress(index + 1)
        }
        val entries = done.groupBy { it.folder }.map { (folder, files) ->
            val first = files.first()
            BackupEntry(first.emulator, first.kind.id, folder, first.root, first.find, first.inside, files.size, files.sumOf { it.size })
        }
        if (done.isNotEmpty()) Backups.write(dir, BackupManifest(device = device, profile = profile, savedOn = savedOn, entries = entries))
        return failed
    }
}

enum class RestoreStatus {
    /** There are files to copy, or files that differ from the ones already here. */
    READY,

    /** Every file is already here, the same. */
    IN_PLACE,
    NOT_INSTALLED,

    /** The emulator has not made its folder yet. */
    NO_FOLDER,

    /** Android keeps the emulator's folder closed and there is no connection. */
    LOCKED,

    /** The files came from a card that is not in this device. */
    NO_VOLUME,
}

/** Where one entry of a backup belongs on this device. */
sealed interface RestoreTarget {
    class At(val path: String, val door: TreeDoor) : RestoreTarget
    data object NotInstalled : RestoreTarget
    data object NoFolder : RestoreTarget
    data object Locked : RestoreTarget
    data object NoVolume : RestoreTarget
}

class RestoreFile(val from: String, val to: String, val size: Long, val door: TreeDoor)

/**
 * One emulator's files of one kind. fresh: files this device does not have. differing: files
 * it has with other contents. same: files it already has, identical. folders: where they go.
 */
class RestoreRow(
    val emulator: String,
    val kind: BackupKind,
    val status: RestoreStatus,
    val fresh: List<RestoreFile> = emptyList(),
    val differing: List<RestoreFile> = emptyList(),
    val same: Int = 0,
    val folders: List<String> = emptyList(),
) {
    val key: String get() = "$emulator/${kind.id}"
}

/** Compares a backup with this device, and copies it back. No Android code here. */
object RestorePlanner {
    /**
     * Works out what restoring would do. Nothing is written. locate says where an entry's
     * folder is on this device. BIOS files are left to the BIOS screen, which finds them
     * inside the backup by itself.
     */
    fun plan(backup: FoundBackup, locate: (BackupEntry) -> RestoreTarget): List<RestoreRow> {
        val rows = LinkedHashMap<String, RestoreRow>()
        for (entry in backup.manifest.entries) {
            val kind = BackupKind.of(entry.kind) ?: continue
            if (kind == BackupKind.BIOS) continue
            val row = when (val target = locate(entry)) {
                is RestoreTarget.At -> compare(entry, kind, File(backup.dir, entry.folder), target)
                RestoreTarget.NotInstalled -> RestoreRow(entry.emulator, kind, RestoreStatus.NOT_INSTALLED)
                RestoreTarget.NoFolder -> RestoreRow(entry.emulator, kind, RestoreStatus.NO_FOLDER)
                RestoreTarget.Locked -> RestoreRow(entry.emulator, kind, RestoreStatus.LOCKED)
                RestoreTarget.NoVolume -> RestoreRow(entry.emulator, kind, RestoreStatus.NO_VOLUME)
            }
            rows[row.key] = rows[row.key]?.let { merge(it, row) } ?: row
        }
        return rows.values.sortedWith(compareBy<RestoreRow> { it.emulator.lowercase() }.thenBy { it.kind.ordinal })
    }

    private fun compare(entry: BackupEntry, kind: BackupKind, folder: File, target: RestoreTarget.At): RestoreRow {
        val fresh = ArrayList<RestoreFile>()
        val differing = ArrayList<RestoreFile>()
        var same = 0
        val root = target.path.trimEnd('/')
        for ((path, size) in DirectTree.walk(folder.path, emptySet())) {
            val from = File(folder, path).path
            val file = RestoreFile(from, "$root/$path", size, target.door)
            val here = try {
                target.door.size(file.to)
            } catch (_: Exception) {
                null
            }
            when {
                here == null -> fresh += file
                here == size && sameContents(file) -> same += 1
                else -> differing += file
            }
        }
        val status = if (fresh.isEmpty() && differing.isEmpty()) RestoreStatus.IN_PLACE else RestoreStatus.READY
        return RestoreRow(entry.emulator, kind, status, fresh, differing, same, listOf(root))
    }

    private fun sameContents(file: RestoreFile): Boolean =
        try {
            DirectTree.md5(file.from) == file.door.md5(file.to)
        } catch (_: Exception) {
            false
        }

    /** An emulator can keep one kind of file in two folders. They are shown as one row. */
    private fun merge(a: RestoreRow, b: RestoreRow): RestoreRow {
        val reachable = listOf(a, b).filter { it.status == RestoreStatus.READY || it.status == RestoreStatus.IN_PLACE }
        if (reachable.isEmpty()) return a
        val status = if (reachable.any { it.status == RestoreStatus.READY }) RestoreStatus.READY else RestoreStatus.IN_PLACE
        return RestoreRow(
            a.emulator,
            a.kind,
            status,
            reachable.flatMap { it.fresh },
            reachable.flatMap { it.differing },
            reachable.sumOf { it.same },
            reachable.flatMap { it.folders },
        )
    }

    /** How many files restoring these rows would write. */
    fun count(rows: List<RestoreRow>, replace: Boolean): Int =
        rows.sumOf { it.fresh.size + if (replace) it.differing.size else 0 }

    /**
     * Copies the rows' files into place. A file that differs is only replaced when replace is
     * set, and then this device's copy is kept beside it. Returns the targets not written.
     */
    fun apply(rows: List<RestoreRow>, replace: Boolean, progress: (Int) -> Unit = {}): List<String> {
        val failed = ArrayList<String>()
        var done = 0
        for (row in rows) {
            for (file in row.fresh) {
                try {
                    file.door.copy(file.from, file.to)
                } catch (_: Exception) {
                    failed += file.to
                }
                done += 1
                progress(done)
            }
            if (!replace) continue
            for (file in row.differing) {
                try {
                    file.door.replace(file.from, file.to)
                } catch (_: Exception) {
                    failed += file.to
                }
                done += 1
                progress(done)
            }
        }
        return failed
    }
}
