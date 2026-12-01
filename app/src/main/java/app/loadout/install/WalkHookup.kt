package app.loadout.install

import android.content.Context
import app.loadout.data.Catalog
import app.loadout.data.Emulator
import app.loadout.data.SystemRecipe
import app.loadout.device.DeviceInfo
import app.loadout.storage.BiosRow
import app.loadout.storage.BiosStatus
import app.loadout.storage.EsdePick
import app.loadout.storage.EsdeRow
import app.loadout.storage.EsdeStatus
import app.loadout.storage.RestoreRow
import app.loadout.storage.RestoreStatus
import app.loadout.storage.SettingsRow
import app.loadout.storage.SettingsStatus
import app.loadout.storage.VolumeScan

/**
 * Everything the walkthrough's "apply" step would write, read in one go: ES-DE's emulator
 * choices, the BIOS files and the emulators' settings. Each is what its own screen shows.
 */
class ApplyPlan(val esde: EsdeView, val bios: BiosView, val settings: SettingsView) {
    /**
     * On a device being set up, every system is pointed at its emulator, and an emulator
     * ES-DE does not know is added. A choice the user made inside ES-DE is left alone.
     */
    val esdeRows: List<EsdeRow>
        get() = (esde as? EsdeView.Ready)?.rows.orEmpty().filter {
            (it.status == EsdeStatus.CHANGE || it.status == EsdeStatus.ADDABLE) && !it.replacesUserChoice
        }
    val theme: String? get() = (esde as? EsdeView.Ready)?.themeOffer
    val biosRows: List<BiosRow> get() = (bios as? BiosView.Ready)?.rows.orEmpty().filter { it.status == BiosStatus.COPY }
    val biosFiles: Int get() = biosRows.sumOf { it.copies.size }
    val settingsRows: List<SettingsRow>
        get() = (settings as? SettingsView.Ready)?.rows.orEmpty().filter { it.status == SettingsStatus.READY }
    val settingsFiles: Int get() = settingsRows.sumOf { it.files.size }

    fun count(off: Set<String>): Int =
        (if (WalkHookup.ESDE in off) 0 else esdeRows.size + if (theme != null) 1 else 0) +
            (if (WalkHookup.BIOS in off) 0 else biosFiles) +
            (if (WalkHookup.SETTINGS in off) 0 else settingsFiles)
}

/** What applying did, counted. */
class ApplyResult(val written: Int, val failed: Int)

/** What the walkthrough ends on: what is in place, and what is left for the user. */
class WalkOutcome(val done: List<String>, val needsYou: List<String>)

/** Runs the screens' own loading and applying together, for the walkthrough. Off the main thread. */
object WalkHookup {
    const val ESDE = "esde"
    const val BIOS = "bios"
    const val SETTINGS = "settings"

    fun load(
        context: Context,
        catalog: Catalog,
        device: DeviceInfo,
        picks: List<Pair<SystemRecipe, Emulator>>,
        volume: VolumeScan?,
    ): ApplyPlan {
        val esdePicks = picks.map { (recipe, emulator) ->
            EsdePick(
                recipe = recipe,
                emulator = emulator,
                folderName = volume?.card?.folderFor(recipe.id)?.name,
                installedPackage = InstallManager.findInstalled(context, emulator)?.packageId,
            )
        }
        return ApplyPlan(
            esde = EsdeHookup.load(context, esdePicks),
            bios = BiosHookup.load(context, picks, volume),
            settings = SettingsHookup.load(context, catalog, device),
        )
    }

    /** Writes the parts that are not switched off: BIOS first, then settings, then ES-DE. */
    fun apply(context: Context, plan: ApplyPlan, off: Set<String>): ApplyResult {
        var written = 0
        var failed = 0
        if (BIOS !in off && plan.biosRows.isNotEmpty()) {
            val bad = BiosHookup.apply(plan.biosRows).size
            failed += bad
            written += plan.biosFiles - bad
        }
        if (SETTINGS !in off && plan.settingsRows.isNotEmpty()) {
            val bad = SettingsHookup.apply(plan.settingsRows).size
            failed += bad
            written += plan.settingsFiles - bad
        }
        if (ESDE !in off) {
            if (plan.esdeRows.isNotEmpty()) {
                val bad = EsdeHookup.apply(plan.esdeRows).size
                failed += bad
                written += plan.esdeRows.size - bad
            }
            plan.theme?.let { if (EsdeHookup.applyTheme(context, it)) written += 1 else failed += 1 }
        }
        return ApplyResult(written, failed)
    }

    private fun names(list: List<String>): String = when {
        list.size <= 3 -> list.joinToString(", ")
        else -> list.take(3).joinToString(", ") + " and ${list.size - 3} more"
    }

    /**
     * Sums the device up once the steps are done. installed and missing: the setup's emulators
     * by name. restore: the backup's rows, or null when nothing was restored. plan: read again
     * after applying, so it shows what is still open. fresh: the emulators this walkthrough
     * installed, which are the only ones that still need their own first-run steps. cores:
     * the RetroArch cores the setup uses, to name them.
     */
    fun outcome(
        installed: List<String>,
        missing: List<String>,
        restore: List<RestoreRow>?,
        plan: ApplyPlan?,
        fresh: Collection<String> = emptyList(),
        cores: List<String> = emptyList(),
    ): WalkOutcome {
        val done = ArrayList<String>()
        val needs = ArrayList<String>()

        if (installed.isNotEmpty()) done += if (installed.size == 1) "1 emulator installed" else "${installed.size} emulators installed"
        if (missing.isNotEmpty()) needs += "Not installed: ${names(missing)}. Install them from their system's page."

        if (restore != null) {
            val inPlace = restore.filter { it.status == RestoreStatus.IN_PLACE }.map { it.emulator }.distinct()
            if (inPlace.isNotEmpty()) done += "Saves and settings in place for ${names(inPlace)}"
            val waiting = restore.filter { it.status == RestoreStatus.READY }.map { it.emulator }.distinct()
            if (waiting.isNotEmpty()) needs += "Restore: files are still waiting for ${names(waiting)}."
            val unopened = restore.filter { it.status == RestoreStatus.NO_FOLDER }.map { it.emulator }.distinct()
            if (unopened.isNotEmpty()) needs += "Open once, then restore again: ${names(unopened)}."
            val closed = restore.filter { it.status == RestoreStatus.LOCKED }.map { it.emulator }.distinct()
            if (closed.isNotEmpty()) needs += "Closed by Android, needs wireless debugging: ${names(closed)}."
        }

        when (val esde = plan?.esde) {
            is EsdeView.Ready -> {
                val set = esde.rows.count { it.status == EsdeStatus.ALREADY }
                if (set > 0) done += "ES-DE launches ${if (set == 1) "1 system" else "$set systems"} with your emulators"
                val open = esde.rows.filter { it.status != EsdeStatus.ALREADY }.map { it.title }
                if (open.isNotEmpty()) needs += "ES-DE: check ${names(open)} on the ES-DE tab."
            }
            EsdeView.NotInstalled -> needs += "ES-DE isn't installed. Install it, open it once, then use the ES-DE tab."
            EsdeView.NoDataFolder, EsdeView.NoSystemList -> needs += "ES-DE: open it once and point it at your games, then use the ES-DE tab."
            else -> {}
        }

        (plan?.bios as? BiosView.Ready)?.let { bios ->
            val placed = bios.rows.count { it.status == BiosStatus.IN_PLACE }
            if (placed > 0) done += "BIOS files in place for ${if (placed == 1) "1 system" else "$placed systems"}"
            val absent = bios.rows.filter { it.required && !it.importOnly && (it.status == BiosStatus.MISSING || it.status == BiosStatus.PARTIAL) }
            if (absent.isNotEmpty()) needs += "BIOS not found for ${names(absent.map { it.title })}."
            val toCopy = bios.rows.filter { it.status == BiosStatus.COPY }
            if (toCopy.isNotEmpty()) needs += "BIOS: files still to copy for ${names(toCopy.map { it.title })}."
        }

        (plan?.settings as? SettingsView.Ready)?.let { settings ->
            val matching = settings.rows.count { it.status == SettingsStatus.MATCHES }
            if (matching > 0) done += "Settings fitted for ${if (matching == 1) "1 emulator" else "$matching emulators"}"
            val unopened = settings.rows.filter { it.status == SettingsStatus.NO_FOLDER }.map { it.emulator }
            if (unopened.isNotEmpty()) needs += "Settings: open ${names(unopened)} once, then use the Settings tab."
            val closed = settings.rows.filter { it.status == SettingsStatus.LOCKED }.map { it.emulator }
            if (closed.isNotEmpty()) needs += "Settings closed by Android, needs wireless debugging: ${names(closed)}."
            val open = settings.rows.filter { it.status == SettingsStatus.READY }.map { it.emulator }
            if (open.isNotEmpty()) needs += "Settings still to apply for ${names(open)}."
        }

        // A RetroArch that was already here has its cores; one just installed has none yet.
        if ("RetroArch" in fresh) {
            needs += if (cores.isEmpty()) {
                "RetroArch: run its Online Updater for cores, shaders and overlays."
            } else {
                "RetroArch: in Online Updater, Core Downloader, get ${cores.joinToString(", ")}. Then update shaders and overlays if you use them."
            }
        }
        return WalkOutcome(done, needs)
    }
}
