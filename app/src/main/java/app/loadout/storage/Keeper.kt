package app.loadout.storage

import java.io.File

/** files and bytes that a copy would hold, or did hold. */
data class KeptData(val files: Int, val bytes: Long)

/**
 * Copies an emulator's own folder somewhere safe before the emulator is uninstalled, because
 * Android deletes that folder along with the app. Nothing in the original is changed.
 */
object Keeper {
    /** Folders an emulator rebuilds by itself, which would only make the copy bigger. */
    private val REBUILT = setOf("cache", "shader_cache", "shadercache", "shaders_cache", "logs", "log")

    private fun walk(dir: File, visit: (File) -> Unit) {
        for (child in dir.listFiles().orEmpty()) {
            if (child.isDirectory) {
                if (child.name.lowercase() !in REBUILT) walk(child, visit)
            } else if (child.isFile) {
                visit(child)
            }
        }
    }

    /** What a copy of this folder would hold, or null when Loadout cannot read the folder. */
    fun measure(source: File): KeptData? {
        if (!source.isDirectory || source.list() == null) return null
        var files = 0
        var bytes = 0L
        walk(source) {
            files += 1
            bytes += it.length()
        }
        return KeptData(files, bytes)
    }

    /**
     * Copies source into a new folder under keptRoot named after the emulator. A name already
     * taken gets a number, so an earlier copy is never overwritten. Returns the new folder,
     * or throws when a file could not be copied.
     */
    fun keep(source: File, keptRoot: File, name: String): File {
        val safe = name.replace(Regex("[^A-Za-z0-9 ._-]"), "_").trim().ifBlank { "emulator" }
        var target = File(keptRoot, safe)
        var count = 2
        while (target.exists()) {
            target = File(keptRoot, "$safe $count")
            count += 1
        }
        val prefix = source.path.trimEnd('/') + "/"
        walk(source) { file ->
            val copy = File(target, file.path.removePrefix(prefix))
            copy.parentFile?.mkdirs()
            file.copyTo(copy, overwrite = false)
            if (copy.length() != file.length()) throw java.io.IOException("Copying ${file.name} was cut short.")
        }
        target.mkdirs()
        return target
    }
}
