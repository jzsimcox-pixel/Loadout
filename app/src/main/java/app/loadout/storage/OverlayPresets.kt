package app.loadout.storage

import app.loadout.data.OverlayCatalog
import app.loadout.data.OverlayOption
import java.io.File

/**
 * RetroArch's overlay is a handful of settings: whether one is shown, which file it is, how
 * solid it is drawn, and whether it hides when a controller is connected. For every core
 * they live in retroarch.cfg; for one core they go in that core's override file, which
 * RetroArch reads on top of retroarch.cfg whenever the core starts. No Android code here.
 */
object OverlayPresets {
    /** No overlay at all. */
    const val OFF = "off"

    /** A core with nothing of its own, which gets whatever all cores have. */
    const val SAME = "same"

    /** An overlay Loadout does not offer: RetroArch's touch controls, or one the user chose. */
    const val OWN = "own"

    /** The row that stands for every core. */
    const val ALL = ""

    const val ENABLE = "input_overlay_enable"
    const val PATH = "input_overlay"
    private const val OPACITY = "input_overlay_opacity"

    /** A handheld's own buttons count as a controller, so this has to be off for a bezel to show. */
    private const val HIDE = "input_overlay_hide_when_gamepad_connected"

    /** RetroArch only reads a core's override file with this on. */
    const val OVERRIDES = "auto_overrides_enable"

    private val ours = listOf(ENABLE, PATH, OPACITY, HIDE)

    /** A core's override file: RetroArch keeps it in the core's settings folder. */
    fun overrideFile(configDir: File, core: String): File = File(File(configDir, core), "$core.cfg")

    /** The settings that show this overlay, solid and with the handheld's buttons in use. */
    fun settings(option: OverlayOption, overlayDir: String): Map<String, String> = linkedMapOf(
        ENABLE to "true",
        PATH to "${overlayDir.trimEnd('/')}/${option.path}",
        OPACITY to "1.000000",
        HIDE to "false",
    ).apply { putAll(option.settings) }

    /** Every setting Loadout may have written for an overlay, so all of them can be taken back out. */
    private fun written(catalog: OverlayCatalog): List<String> = ours + catalog.overlays.flatMap { it.settings.keys }.distinct()

    /**
     * Which choice a file's settings amount to. core: the file is a core's override, and
     * inherited is then retroarch.cfg, which supplies whatever the override leaves out.
     */
    fun current(values: Map<String, String>, catalog: OverlayCatalog, core: Boolean, inherited: Map<String, String> = emptyMap()): String {
        val enabled = values[ENABLE]
        val path = values[PATH]?.replace('\\', '/')
        if (core && enabled == null && path == null) return SAME
        if (enabled == "false") return OFF
        val match = path?.let { file -> catalog.overlays.firstOrNull { file.endsWith("/" + it.path) } }
        // An overlay that hides whenever a controller is connected never shows on a handheld.
        if (match == null || values[HIDE] == "true") return OWN
        // One that needs other settings to sit right is only Loadout's with those in place.
        return if (match.settings.all { (name, value) -> (values[name] ?: inherited[name]) == value }) match.id else OWN
    }

    private fun read(file: File): Map<String, String> =
        if (file.isFile) runCatching { RetroArchCfg.read(file.readText()) }.getOrDefault(emptyMap()) else emptyMap()

    /** One row for all cores, then one per core. values: retroarch.cfg. labels: what each core plays. */
    fun rows(
        values: Map<String, String>, configDir: File, catalog: OverlayCatalog, labels: Map<String, String>, picks: Map<String, String>,
    ): List<PickRow> {
        val offered = catalog.overlays.map { Choice(it.id, it.title) }
        fun choices(first: List<Choice>, now: String) = first + offered + if (now == OWN) listOf(Choice(OWN, "Set up another way")) else emptyList()
        val everywhere = current(values, catalog, core = false)
        val all = PickRow(
            key = ALL,
            title = "All cores",
            choices = choices(listOf(Choice(OFF, "Off")), everywhere),
            current = everywhere,
            picked = picks[ALL],
            note = "Shown in every core that has no overlay of its own. A bezel only suits the systems it was drawn for.",
        )
        return listOf(all) + ShaderPresets.cores(configDir).map { core ->
            val now = current(read(overrideFile(configDir, core)), catalog, core = true, inherited = values)
            PickRow(
                key = core,
                title = core,
                choices = choices(listOf(Choice(SAME, "Same as all cores"), Choice(OFF, "Off")), now),
                current = now,
                picked = picks[core],
                // The systems the core plays, then anything else picking this overlay does.
                note = listOf(labels[core].orEmpty(), catalog.byId(picks[core] ?: now)?.settingsNote.orEmpty())
                    .filter { it.isNotEmpty() }.joinToString(". "),
            )
        }
    }

    /** The picks that differ from what is on the device. */
    fun changes(values: Map<String, String>, configDir: File, catalog: OverlayCatalog, picks: Map<String, String>): Map<String, String> =
        picks.filter { (core, id) ->
            val now = if (core == ALL) {
                current(values, catalog, core = false)
            } else {
                current(read(overrideFile(configDir, core)), catalog, core = true, inherited = values)
            }
            id != OWN && id != now
        }

    /** What a change to all cores writes into retroarch.cfg. */
    fun forAll(id: String, catalog: OverlayCatalog, overlayDir: String): Map<String, String> =
        catalog.byId(id)?.let { settings(it, overlayDir) } ?: mapOf(ENABLE to "false")

    /** A file's text with these settings set and those removed, every other line left as it is. */
    fun edit(text: String, set: Map<String, String>, remove: Collection<String>): String {
        val left = LinkedHashMap(set)
        val lines = (if (text.isBlank()) emptyList() else text.split("\n")).mapNotNull { line ->
            val name = line.substringBefore('=').trim()
            when {
                name in left -> "$name = \"${left.remove(name)}\""
                name in remove && '=' in line -> null
                else -> line
            }
        }
        val all = lines.dropLastWhile { it.isBlank() } + left.map { (name, value) -> "$name = \"$value\"" }
        return if (all.isEmpty()) "" else all.joinToString("\n") + "\n"
    }

    /**
     * Writes each core's change into its override file, keeping the file as it was beside it
     * the first time. Settings Loadout does not offer are left alone. Returns the cores not written.
     */
    fun apply(configDir: File, overlayDir: String, catalog: OverlayCatalog, changes: Map<String, String>): List<String> {
        val failed = ArrayList<String>()
        for ((core, id) in changes) {
            if (core == ALL) continue
            try {
                val file = overrideFile(configDir, core)
                val before = if (file.isFile) file.readText() else ""
                val option = catalog.byId(id)
                val after = when {
                    option != null -> edit(before, settings(option, overlayDir), emptyList())
                    id == OFF -> edit(before, mapOf(ENABLE to "false"), written(catalog) - ENABLE)
                    id == SAME -> edit(before, emptyMap(), written(catalog))
                    else -> throw IllegalArgumentException("Unknown overlay $id")
                }
                if (after == before) continue
                val aside = File(file.path + EsdePlanner.BACKUP_SUFFIX)
                if (file.isFile && !aside.exists()) file.copyTo(aside)
                file.parentFile?.mkdirs()
                file.writeText(after)
            } catch (_: Exception) {
                failed += core
            }
        }
        return failed
    }
}
