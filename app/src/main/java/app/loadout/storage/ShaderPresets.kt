package app.loadout.storage

import app.loadout.data.ShaderCatalog
import app.loadout.data.ShaderOption
import java.io.File

/**
 * RetroArch loads a shader by itself when it finds a preset named after the core in that
 * core's settings folder, or one named "global" for every core without its own. This reads
 * and writes those preset files. No Android code here.
 */
object ShaderPresets {
    /** No preset: the core falls back to the one for all cores, or to no shader. */
    const val NONE = "none"

    /** A preset Loadout did not write and does not recognise. It is kept unless another is picked. */
    const val OWN = "own"

    /** The row that stands for every core without a preset of its own. */
    const val ALL = ""

    private val reference = Regex("^\\s*#reference\\s+\"([^\"]+)\"")
    private val notCores = setOf("remaps", "global")

    fun file(configDir: File, core: String): File =
        if (core == ALL) File(configDir, "global.slangp") else File(File(configDir, core), "$core.slangp")

    /** The cores that have a settings folder, which is every core that has been run and changed. */
    fun cores(configDir: File): List<String> =
        configDir.listFiles().orEmpty().filter { it.isDirectory && it.name.lowercase() !in notCores }.map { it.name }.sortedBy { it.lowercase() }

    /** Which shader a preset file holds: one of the catalog's, NONE when there is no file, or OWN. */
    fun current(file: File, catalog: ShaderCatalog): String {
        if (!file.isFile) return NONE
        val target = try {
            file.useLines { lines -> lines.firstNotNullOfOrNull { reference.find(it)?.groupValues?.get(1) } }
        } catch (_: Exception) {
            null
        }
        val path = target?.replace('\\', '/') ?: return OWN
        return catalog.shaders.firstOrNull { path.endsWith("/shaders_slang/${it.path}") }?.id ?: OWN
    }

    /** The preset file's contents: a pointer to the shader, then any settings Loadout changes. */
    fun text(option: ShaderOption, shaderDir: String): String =
        (listOf("#reference \"${shaderDir.trimEnd('/')}/shaders_slang/${option.path}\"") +
            option.params.map { (name, value) -> "$name = \"$value\"" }).joinToString("\n") + "\n"

    /** One row for all cores, then one per core, each showing its preset and what was picked. */
    fun rows(configDir: File, catalog: ShaderCatalog, picks: Map<String, String>): List<PickRow> {
        val offered = listOf(Choice(NONE, "None")) + catalog.shaders.map { Choice(it.id, it.title) }
        return (listOf(ALL) + cores(configDir)).map { core ->
            val now = current(file(configDir, core), catalog)
            PickRow(
                key = core,
                title = if (core == ALL) "All cores" else core,
                choices = if (now == OWN) offered + Choice(OWN, "Your own preset") else offered,
                current = now,
                picked = picks[core],
                note = if (core == ALL) "Used by every core that has no shader of its own." else catalog.cores[core].orEmpty(),
            )
        }
    }

    /** The picks that differ from what is on the device. */
    fun changes(configDir: File, catalog: ShaderCatalog, picks: Map<String, String>): Map<String, String> =
        picks.filter { (core, id) -> id != OWN && id != current(file(configDir, core), catalog) }

    /**
     * Writes each changed preset. A preset that was there is first kept beside itself, ending
     * in .loadout-backup; picking None then leaves no preset. Returns the cores not written.
     */
    fun apply(configDir: File, shaderDir: String, catalog: ShaderCatalog, changes: Map<String, String>): List<String> {
        val failed = ArrayList<String>()
        for ((core, id) in changes) {
            val target = file(configDir, core)
            try {
                val option = catalog.byId(id)
                if (id != NONE && option == null) throw IllegalArgumentException("Unknown shader $id")
                if (target.isFile) {
                    val aside = File(target.path + EsdePlanner.BACKUP_SUFFIX)
                    // The first original is the one worth keeping; later ones were written here.
                    val cleared = if (aside.exists()) target.delete() else target.renameTo(aside)
                    if (!cleared) throw java.io.IOException("Couldn't set ${target.name} aside.")
                }
                if (option != null) {
                    target.parentFile?.mkdirs()
                    target.writeText(text(option, shaderDir))
                }
            } catch (_: Exception) {
                failed += core
            }
        }
        return failed
    }
}
