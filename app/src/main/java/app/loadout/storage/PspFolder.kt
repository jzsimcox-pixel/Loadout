package app.loadout.storage

import java.io.File

/**
 * Where PPSSPP keeps its PSP folder, which holds its settings, saves and save states.
 *
 * PPSSPP asks where to keep it the first time it opens, so it can be on internal storage, on
 * the card, or inside PPSSPP's own folder. PPSSPP writes the place it was given in a small file.
 */
object PspFolder {
    /** The file in PPSSPP's own folder that holds the folder the user chose. */
    private const val POINTER = "memstick_dir.txt"

    /**
     * internal: internal storage. pkg: PPSSPP's package. cards: any SD cards.
     * Falls back to the places PPSSPP uses by default, and last to its own folder.
     */
    fun find(internal: File, pkg: String, cards: List<File> = emptyList()): File {
        val own = File(internal, "Android/data/$pkg/files")
        val chosen = try {
            File(own, POINTER).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.startsWith("/") }
        } catch (_: Exception) {
            null
        }
        if (chosen != null) return File(chosen, "PSP")
        val candidates = listOf(File(internal, "PSP"), File(own, "PSP")) + cards.map { File(it, "PSP") }
        return candidates.firstOrNull { File(it, "SYSTEM").isDirectory } ?: File(own, "PSP")
    }
}
