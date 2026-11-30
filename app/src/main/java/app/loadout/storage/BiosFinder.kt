package app.loadout.storage

import app.loadout.data.BiosCatalog
import app.loadout.data.BiosFile
import app.loadout.data.BiosSet
import java.io.File
import java.security.MessageDigest

/** A way of placing BIOS files. Mirrors FileDoor, but for whole files instead of text. */
interface BiosDoor {
    fun isDir(path: String): Boolean

    /** The file's size, or null when it does not exist. */
    fun size(path: String): Long?

    /** The files directly inside a folder, name to size. Empty when the folder does not exist. */
    fun list(dir: String): Map<String, Long>

    /** Copies the file to a path that must not exist yet. Throws when that fails. */
    fun copy(source: File, target: String)
}

/** Plain file access, for everything outside Android's closed folders. */
object DirectBiosDoor : BiosDoor {
    override fun isDir(path: String): Boolean = File(path).let { it.isDirectory && it.list() != null }

    override fun size(path: String): Long? = File(path).takeIf { it.isFile }?.length()

    override fun list(dir: String): Map<String, Long> =
        File(dir).listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.length() }

    override fun copy(source: File, target: String) {
        val file = File(target)
        file.parentFile?.mkdirs()
        source.copyTo(file, overwrite = false)
    }
}

/**
 * A BIOS file found on the device. entry is null for a copy recognised by its contents
 * whose fingerprint is not in the list.
 */
data class FoundBios(val file: File, val set: BiosSet, val entry: BiosFile?) {
    /** Two finds with the same key are copies of the same BIOS. */
    val key: String get() = entry?.name ?: file.name.lowercase()
}

/** Finds BIOS files by fingerprint. Read-only: nothing here creates, moves or deletes a file. */
object BiosScanner {
    private const val MAX_DEPTH = 6
    private const val PS2_SIZE = 4L * 1024 * 1024
    private val SKIPPED = setOf("android", "dcim", "pictures", "movies", "music", "lost.dir")
    private val ROM_FOLDERS = setOf("roms")
    private val BIOS_FOLDERS = setOf("bios", "system")

    fun md5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** A PS2 BIOS lists its own contents, and the list always names these three entries. */
    fun looksLikePs2(file: File): Boolean {
        if (file.length() != PS2_SIZE) return false
        val text = String(file.readBytes(), Charsets.ISO_8859_1)
        return "RESET" in text && "ROMDIR" in text && "ROMVER" in text
    }

    private class Index(catalog: BiosCatalog) {
        val byMd5 = HashMap<String, Pair<BiosSet, BiosFile>>()
        val loose = HashMap<String, Pair<BiosSet, BiosFile>>()
        val sizes = HashSet<Long>()
        val ps2: BiosSet? = catalog.sets.firstOrNull { it.sniff == "ps2" }
        val named = catalog.sets.flatMap { set -> set.names.map { Regex(it) to set } }

        init {
            for (set in catalog.sets) for (file in set.files) {
                sizes += file.size
                for (hash in file.md5) byMd5.getOrPut(hash.lowercase()) { set to file }
                if (file.loose) loose[file.name.substringAfterLast('/').lowercase()] = set to file
            }
            if (ps2 != null) sizes += PS2_SIZE
        }
    }

    /** Recognises one file, or returns null. Only files of a known size are read. */
    private fun recognise(file: File, index: Index): FoundBios? {
        // Keys and firmware go by name: their contents differ from console to console.
        index.named.firstOrNull { (pattern, _) -> pattern.containsMatchIn(file.name) }?.let { (_, set) ->
            return FoundBios(file, set, null)
        }
        val size = file.length()
        if (size !in index.sizes) return null
        index.byMd5[md5(file)]?.let { (set, entry) -> return FoundBios(file, set, entry) }
        index.loose[file.name.lowercase()]?.let { (set, entry) ->
            if (entry.size == size) return FoundBios(file, set, entry)
        }
        val ps2 = index.ps2
        if (ps2 != null && looksLikePs2(file)) return FoundBios(file, ps2, null)
        return null
    }

    /**
     * Walks each root and returns every BIOS file it recognises. ROM folders, media folders,
     * hidden folders and Android's own folders are not entered.
     */
    fun scan(roots: List<File>, catalog: BiosCatalog): List<FoundBios> {
        val index = Index(catalog)
        val found = ArrayList<FoundBios>()
        fun walk(dir: File, depth: Int, insideRoms: Boolean) {
            for (child in dir.listFiles().orEmpty().sortedBy { it.name.lowercase() }) {
                val name = child.name.lowercase()
                if (child.isDirectory) {
                    // A ROMs folder is only searched for a BIOS folder kept inside it.
                    val enter = when {
                        depth >= MAX_DEPTH || name.startsWith(".") || name in SKIPPED -> false
                        insideRoms -> name in BIOS_FOLDERS
                        else -> true
                    }
                    if (enter) walk(child, depth + 1, name in ROM_FOLDERS)
                } else if (child.isFile && !insideRoms) {
                    try {
                        recognise(child, index)?.let { found += it }
                    } catch (_: Exception) {
                        // A file that cannot be read is not a BIOS Loadout can use.
                    }
                }
            }
        }
        for (root in roots) walk(root, 0, false)
        return found
    }
}

/** One file to copy. label says where it is going, in words. */
class BiosCopy(val source: File, val target: String, val door: BiosDoor, val label: String)

enum class BiosStatus { IN_PLACE, COPY, PARTIAL, MISSING }

/** How a system's BIOS stands inside its standalone emulator's own folder. */
enum class StandaloneState { NONE, PLACED, COPY, LOCKED, NO_FOLDER, CHOOSE }

/**
 * found: different BIOS files recognised for the system. needed: how many the system wants.
 * skipped: files left alone because another file already has their name.
 */
data class BiosRow(
    val systemId: String,
    val title: String,
    val status: BiosStatus,
    val required: Boolean,
    val found: Int,
    val needed: Int,
    val copies: List<BiosCopy>,
    val emulator: String,
    val standalone: StandaloneState,
    val skipped: Int = 0,
    /** The emulator keeps BIOS files in a place of its own, which may hold one Loadout cannot see. */
    val ownFolder: Boolean = false,
    /** BIOS files already sitting in the emulator's own folder, when Loadout could look. */
    val inEmulator: List<String> = emptyList(),
    /** Keys or firmware the emulator imports itself. locations: where each file was found. */
    val importOnly: Boolean = false,
    val what: String = "",
    val locations: List<String> = emptyList(),
)

/** One selected system: its title, the emulator in use, and that emulator's BIOS folder if it has one. */
data class BiosPick(
    val systemId: String,
    val title: String,
    val emulator: String,
    val standaloneDir: String?,
    /** The emulator is installed and keeps its own BIOS setting that Loadout cannot fill in. */
    val chooseInApp: Boolean = false,
    /** The emulator's name with its RetroArch core, such as "RetroArch (Beetle Saturn)". */
    val fullName: String = emulator,
)

object BiosPlanner {
    private val HOME_NAMES = setOf("bios", "system")
    private val protectedFolder = Regex("/Android/(data|obb)(/|$)")

    private fun same(a: String, b: String): Boolean = a.equals(b, ignoreCase = true)

    /** The folder a found file suggests as the BIOS folder. */
    private fun vote(found: FoundBios): File {
        var dir = found.file.parentFile ?: return found.file
        var up: File? = dir
        repeat(3) {
            val here = up ?: return@repeat
            if (here.name.lowercase() in HOME_NAMES) return here
            up = here.parentFile
        }
        // "BIOS/dc/dc_boot.bin" points at "BIOS", not at "BIOS/dc".
        val inner = found.entry?.name?.substringBeforeLast('/', "").orEmpty()
        if (inner.isNotEmpty() && found.file.path.endsWith("/${found.entry?.name}", ignoreCase = true)) {
            repeat(inner.split('/').size) { dir = dir.parentFile ?: dir }
        }
        return dir
    }

    /** The folder holding the most recognised files, or fallback when none were found. */
    fun home(found: List<FoundBios>, fallback: File): File {
        // Keys and firmware are often kept beside an emulator, so they don't say where the BIOS folder is.
        val votes = found.filterNot { it.set.importOnly }.groupingBy { vote(it) }.eachCount()
        return votes.entries.sortedWith(
            compareByDescending<Map.Entry<File, Int>> { it.value }
                .thenByDescending { it.key.name.lowercase() in HOME_NAMES }
                .thenBy { it.key.path.length },
        ).firstOrNull()?.key ?: fallback
    }

    private fun inHome(found: FoundBios, home: File): Boolean {
        val prefix = home.path.trimEnd('/') + "/"
        if (!found.file.path.startsWith(prefix, ignoreCase = true)) return false
        val entry = found.entry
        return found.set.keepName || entry == null || same(found.file.path.substring(prefix.length), entry.name)
    }

    private fun targetName(found: FoundBios): String =
        if (found.set.keepName || found.entry == null) found.file.name else found.entry.name

    /**
     * Works out what each selected system has and what would be copied. Nothing is written.
     * closedDoor reaches the folders Android keeps closed, or is null without a connection.
     */
    fun plan(
        picks: List<BiosPick>,
        catalog: BiosCatalog,
        found: List<FoundBios>,
        home: File,
        closedDoor: BiosDoor? = null,
        direct: BiosDoor = DirectBiosDoor,
    ): List<BiosRow> = picks.mapNotNull { pick ->
        val set = catalog.forSystem(pick.systemId) ?: return@mapNotNull null
        val mine = found.filter { it.set.system == set.system }
        val byKey = mine.groupBy { it.key }
        if (set.importOnly) {
            // Nothing is copied: the emulator takes these in itself, so the row says where they are.
            return@mapNotNull BiosRow(
                systemId = pick.systemId,
                title = pick.title,
                status = if (byKey.isEmpty()) BiosStatus.MISSING else BiosStatus.IN_PLACE,
                required = set.need == "required",
                found = byKey.size,
                needed = 1,
                copies = emptyList(),
                emulator = pick.emulator,
                standalone = StandaloneState.NONE,
                ownFolder = true,
                importOnly = true,
                what = set.what,
                // Keys first, then the rest with the newest-looking name on top.
                locations = byKey.values.map { it.first().file }
                    .sortedWith(compareByDescending<File> { it.name.endsWith(".keys", ignoreCase = true) }.thenByDescending { it.name.lowercase() })
                    .map { it.path },
            )
        }
        val placedKeys = byKey.filterValues { copies -> copies.any { inHome(it, home) } }.keys

        val copies = ArrayList<BiosCopy>()
        var skipped = 0
        for ((key, group) in byKey) {
            if (key in placedKeys) continue
            val source = group.first()
            val target = File(home, targetName(source)).path
            if (direct.size(target) != null) skipped += 1 else copies += BiosCopy(source.file, target, direct, "BIOS folder")
        }

        // The emulator's own folder, when it keeps one.
        var inEmulator = emptyList<String>()
        val dir = pick.standaloneDir
        val standalone = when {
            mine.isEmpty() -> StandaloneState.NONE
            dir == null -> if (pick.chooseInApp) StandaloneState.CHOOSE else StandaloneState.NONE
            else -> try {
                val anchor = File(dir).parent ?: dir
                val closed = protectedFolder.containsMatchIn(dir)
                val door = when {
                    direct.isDir(anchor) -> direct
                    closed && closedDoor != null && closedDoor.isDir(anchor) -> closedDoor
                    else -> null
                }
                if (door == null) {
                    if (closed && closedDoor == null) StandaloneState.LOCKED else StandaloneState.NO_FOLDER
                } else {
                    // Best first: the order of the list, then anything recognised only by its contents.
                    val best = byKey.values.map { it.first() }.sortedBy { source ->
                        val place = source.entry?.let { set.files.indexOf(it) } ?: -1
                        if (place < 0) Int.MAX_VALUE else place
                    }
                    val there = door.list(dir)
                    val sizes = set.files.map { it.size }.toSet() + mine.map { it.file.length() }
                    inEmulator = there.filterValues { it in sizes }.keys.sorted()
                    val names = there.keys.map { it.lowercase() }
                    val sending = when {
                        // Every file is needed, so each missing one is sent.
                        set.mode == "all" -> best.filter { targetName(it).substringAfterLast('/').lowercase() !in names }
                        // One is enough. An emulator that already has a BIOS is left as it is.
                        inEmulator.isEmpty() -> best.take(1)
                        else -> emptyList()
                    }
                    copies += sending.map { source ->
                        BiosCopy(source.file, "$dir/${targetName(source).substringAfterLast('/')}", door, pick.emulator)
                    }
                    if (sending.isNotEmpty()) StandaloneState.COPY else StandaloneState.PLACED
                }
            } catch (_: Exception) {
                // The connection dropped while looking. Nothing is planned for that folder.
                StandaloneState.LOCKED
            }
        }

        val wanted = set.files.map { it.name }
        val needed = if (set.mode == "all") wanted.size else 1
        val have = if (set.mode == "all") wanted.count { it in byKey } else minOf(1, byKey.size)
        val settled = if (set.mode == "all") wanted.all { it in placedKeys } else placedKeys.isNotEmpty()
        val status = when {
            copies.isNotEmpty() -> BiosStatus.COPY
            have < needed && byKey.isNotEmpty() -> BiosStatus.PARTIAL
            byKey.isEmpty() -> BiosStatus.MISSING
            settled -> BiosStatus.IN_PLACE
            else -> BiosStatus.PARTIAL
        }
        BiosRow(
            systemId = pick.systemId,
            title = pick.title,
            status = status,
            required = set.need == "required" && pick.emulator !in set.optionalWith && pick.fullName !in set.optionalWith,
            found = byKey.size,
            needed = needed,
            copies = copies,
            emulator = pick.emulator,
            standalone = standalone,
            skipped = skipped,
            ownFolder = pick.standaloneDir != null || pick.chooseInApp,
            inEmulator = inEmulator,
        )
    }

    /** Copies the planned files. Nothing is replaced. Returns the targets that could not be written. */
    fun apply(rows: List<BiosRow>): List<String> {
        val failed = ArrayList<String>()
        for (copy in rows.flatMap { it.copies }) {
            try {
                if (copy.door.size(copy.target) != null) {
                    failed += copy.target
                    continue
                }
                copy.door.copy(copy.source, copy.target)
                if (copy.door.size(copy.target) != copy.source.length()) failed += copy.target
            } catch (_: Exception) {
                failed += copy.target
            }
        }
        return failed
    }
}
