package app.loadout.storage

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A backup packed into one file, to send somewhere or carry to another device. folder: the
 * backup's folder name inside the file. files and bytes: what it holds once unpacked.
 */
class ZippedBackup(val file: File, val folder: String, val manifest: BackupManifest, val files: Int, val bytes: Long)

/** dir: the backup as it now stands. failed: files that could not be written, by name. */
class ArchiveResult(val dir: File, val failed: List<String>)

/**
 * Looks after finished backups: packing one into a zip file, reading and unpacking such a
 * file, copying a backup to another place, and deleting one. Only folders and files that
 * are Loadout's own backups are ever touched. No Android code here.
 */
object BackupArchive {
    const val PREFIX = "Loadout-backup-"
    private const val SETUP = "setup.json"

    fun fileName(backup: FoundBackup): String = PREFIX + Backups.safeName(backup.dir.name).replace(' ', '-') + ".zip"

    /**
     * Packs a backup's folder into target, with the setup saved for its device when there is
     * one. The file only takes its name once it is complete.
     */
    fun export(backup: FoundBackup, setup: File?, target: File, progress: (Int) -> Unit = {}): File {
        val part = File(target.path + DirectTree.PART_SUFFIX)
        target.parentFile?.mkdirs()
        val top = backup.dir.name
        var done = 0
        try {
            ZipOutputStream(part.outputStream().buffered()).use { zip ->
                fun add(file: File, name: String) {
                    zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                // The manifest goes in first, so a reader finds out what the file is at once.
                add(File(backup.dir, Backups.MANIFEST), "$top/${Backups.MANIFEST}")
                if (setup != null && setup.isFile) add(setup, SETUP)
                for (file in backup.dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
                    val name = file.relativeTo(backup.dir).invariantSeparatorsPath
                    if (name == Backups.MANIFEST || DirectTree.isLoadoutsOwn(file.name)) continue
                    add(file, "$top/$name")
                    done += 1
                    progress(done)
                }
            }
            target.delete()
            if (!part.renameTo(target)) throw IOException("Couldn't finish ${target.name}.")
        } catch (error: Exception) {
            part.delete()
            throw error
        }
        return target
    }

    /** What a zip file holds, or null when it is not one of Loadout's backups. */
    fun read(file: File): ZippedBackup? = try {
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList().filterNot { it.isDirectory }
            val manifest = entries.firstOrNull { it.name.count { c -> c == '/' } == 1 && it.name.endsWith("/${Backups.MANIFEST}") }
            val folder = manifest?.name?.substringBefore('/')
            if (manifest == null || folder.isNullOrBlank() || folder == "." || folder == "..") {
                null
            } else {
                val inside = entries.filter { it.name.startsWith("$folder/") && it.name != manifest.name }
                ZippedBackup(
                    file = file,
                    folder = folder,
                    manifest = Backups.parse(zip.getInputStream(manifest).bufferedReader().use { it.readText() }),
                    files = inside.size,
                    bytes = inside.sumOf { maxOf(0L, it.size) },
                )
            }
        }
    } catch (_: Exception) {
        null
    }

    /** Every zipped backup in these folders, newest first. Only files with Loadout's own name are opened. */
    fun find(folders: List<File>): List<ZippedBackup> =
        folders.distinctBy { it.path }
            .flatMap { it.listFiles().orEmpty().filter { file -> file.isFile && file.name.startsWith(PREFIX, ignoreCase = true) && file.name.endsWith(".zip", ignoreCase = true) } }
            .mapNotNull { read(it) }
            .sortedWith(compareByDescending<ZippedBackup> { it.manifest.savedOn }.thenByDescending { it.file.name })

    /** True when a path made from a name in a zip file stays inside dir. */
    private fun inside(dir: File, target: File): Boolean =
        target.canonicalPath.startsWith(dir.canonicalPath + File.separator)

    /**
     * Unpacks a zipped backup into volume's backup folder, under a name not in use. The
     * manifest is written last, so one that was cut short is never offered for restoring.
     * The setup it carries is put beside the backups unless that device's setup is there.
     */
    fun unpack(zipped: ZippedBackup, volume: File, progress: (Int) -> Unit = {}): ArchiveResult {
        val dir = Backups.freeDir(File(volume, Backups.FOLDER), zipped.folder)
        val failed = ArrayList<String>()
        var done = 0
        var manifestText: String? = null
        ZipFile(zipped.file).use { zip ->
            for (entry in zip.entries().toList().filterNot { it.isDirectory }) {
                if (entry.name == SETUP) {
                    val setup = SetupFiles.fileFor(volume, zipped.manifest.profile)
                    if (!setup.exists()) {
                        setup.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input -> setup.outputStream().use { input.copyTo(it) } }
                    }
                    continue
                }
                if (!entry.name.startsWith("${zipped.folder}/")) continue
                val name = entry.name.removePrefix("${zipped.folder}/")
                if (name == Backups.MANIFEST) {
                    manifestText = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    continue
                }
                val target = File(dir, name)
                try {
                    // A name that would climb out of the backup's folder is never written.
                    if (!inside(dir, target)) throw IOException("Unsafe name.")
                    target.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                    if (entry.time > 0) target.setLastModified(entry.time)
                } catch (_: Exception) {
                    target.delete()
                    failed += name
                }
                done += 1
                progress(done)
            }
        }
        val text = manifestText ?: throw IOException("The file has no manifest.")
        dir.mkdirs()
        File(dir, Backups.MANIFEST).writeText(text)
        return ArchiveResult(dir, failed)
    }

    /** Copies a backup into volume's backup folder, under a name not in use. The manifest goes last. */
    fun copy(backup: FoundBackup, volume: File, progress: (Int) -> Unit = {}): ArchiveResult {
        val dir = Backups.freeDir(File(volume, Backups.FOLDER), backup.dir.name)
        val failed = ArrayList<String>()
        var done = 0
        for (file in backup.dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
            val name = file.relativeTo(backup.dir).invariantSeparatorsPath
            if (name == Backups.MANIFEST || DirectTree.isLoadoutsOwn(file.name)) continue
            try {
                DirectTree.copy(file.path, File(dir, name).path)
            } catch (_: Exception) {
                failed += name
            }
            done += 1
            progress(done)
        }
        dir.mkdirs()
        File(backup.dir, Backups.MANIFEST).copyTo(File(dir, Backups.MANIFEST), overwrite = true)
        return ArchiveResult(dir, failed)
    }

    /** True for a folder that is one of Loadout's backups: inside a backup folder, with a manifest. */
    fun isBackup(dir: File): Boolean =
        dir.isDirectory && File(dir, Backups.MANIFEST).isFile &&
            dir.parentFile?.invariantSeparatorsPath?.endsWith("/" + Backups.FOLDER) == true

    /** Deletes a backup's folder. Anything that is not one of Loadout's backups is refused. */
    fun delete(backup: FoundBackup): Boolean = isBackup(backup.dir) && backup.dir.deleteRecursively()

    /** Deletes a zipped backup. Only a file with Loadout's own name is ever removed. */
    fun delete(zipped: ZippedBackup): Boolean =
        zipped.file.name.startsWith(PREFIX, ignoreCase = true) && zipped.file.name.endsWith(".zip", ignoreCase = true) && zipped.file.delete()
}
