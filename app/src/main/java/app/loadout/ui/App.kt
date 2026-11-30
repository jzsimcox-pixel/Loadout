package app.loadout.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.loadout.data.Catalog
import app.loadout.data.Emulator
import app.loadout.data.SystemRecipe
import app.loadout.debug.DebugLink
import app.loadout.debug.GuideNotice
import app.loadout.debug.LinkSteps
import app.loadout.debug.LinkChecks
import app.loadout.debug.LinkResult
import app.loadout.debug.LinkStep
import app.loadout.debug.PairingService
import app.loadout.device.DeviceDetector
import app.loadout.install.AppMatcher
import app.loadout.install.BiosHookup
import app.loadout.install.BiosView
import app.loadout.install.Drivers
import app.loadout.install.DriversView
import app.loadout.install.EsdeHookup
import app.loadout.install.EsdeView
import app.loadout.install.InstallManager
import app.loadout.install.InstallState
import app.loadout.install.SettingsHookup
import app.loadout.install.SettingsView
import app.loadout.install.ThemeInstaller
import app.loadout.install.Updates
import app.loadout.install.UpdatesView
import app.loadout.storage.EsdePick
import app.loadout.storage.Keeper
import app.loadout.storage.LogoIndex
import app.loadout.storage.LogoRenderer
import app.loadout.storage.Prefs
import app.loadout.storage.SetupFile
import app.loadout.storage.SetupFiles
import app.loadout.storage.Storage
import app.loadout.storage.VolumeScan
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Screen {
    data object Detect : Screen
    data object Systems : Screen
    data class Detail(val systemId: String, val fromReview: Boolean) : Screen
    data object Review : Screen
    data object Theme : Screen
    data object Esde : Screen
    data object Bios : Screen
    data object Tools : Screen
    data object Drivers : Screen
    data object Updates : Screen
    data object Settings : Screen
    data object Link : Screen
}

@Composable
fun LoadoutApp(catalog: Catalog, resumeCount: Int, crashReport: String?, onCrashSeen: () -> Unit) {
    var showCrash by remember { mutableStateOf(crashReport != null) }
    if (showCrash && crashReport != null) {
        CrashScreen(report = crashReport) {
            onCrashSeen()
            showCrash = false
        }
        return
    }
    val context = LocalContext.current
    val device = remember { DeviceDetector.detect(context) }

    var screen by remember { mutableStateOf<Screen>(Screen.Detect) }
    var hasAccess by remember { mutableStateOf(Storage.hasAccess()) }
    var volume by remember { mutableStateOf<VolumeScan?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var rescanCount by remember { mutableIntStateOf(0) }
    // null means the user has never chosen, so the card scan decides the starting set.
    var selected by remember { mutableStateOf(Prefs.loadSelection(context)) }

    LaunchedEffect(resumeCount, rescanCount) {
        hasAccess = Storage.hasAccess()
        if (hasAccess) {
            scanning = true
            val result = withContext(Dispatchers.IO) { Storage.scan(context, catalog) }
            volume = result
            scanning = false
            if (selected == null) {
                selected = result.card.systems.filterValues { it.games > 0 }.keys.toSet()
            }
        }
    }

    val choices = remember { mutableStateMapOf<String, String>() }
    // Logos found on the device, by system id. Empty until the scan has run.
    var logos by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var logoNote by remember { mutableStateOf("") }
    var logosLoaded by remember { mutableStateOf(false) }
    var themeSkipped by remember { mutableStateOf(false) }
    var esdeView by remember { mutableStateOf<EsdeView>(EsdeView.Loading) }
    var esdeMessage by remember { mutableStateOf<String?>(null) }
    var esdeReload by remember { mutableIntStateOf(0) }
    var biosView by remember { mutableStateOf<BiosView>(BiosView.Loading) }
    var biosMessage by remember { mutableStateOf<String?>(null) }
    var biosReload by remember { mutableIntStateOf(0) }
    var toolsMessage by remember { mutableStateOf<String?>(null) }
    var toolsReload by remember { mutableIntStateOf(0) }
    var savedSetups by remember { mutableStateOf<List<Pair<File, SetupFile>>>(emptyList()) }
    var shaderOn by remember { mutableStateOf(Prefs.loadOption(context, "shader") == "on") }
    var hotkeysOn by remember { mutableStateOf(Prefs.loadOption(context, "hotkeys") != "off") }
    var driversView by remember { mutableStateOf<DriversView>(DriversView.Loading) }
    var driversMessage by remember { mutableStateOf<String?>(null) }
    var driversWorking by remember { mutableStateOf<String?>(null) }
    var driversReload by remember { mutableIntStateOf(0) }
    var updatesView by remember { mutableStateOf<UpdatesView>(UpdatesView.Loading) }
    var updatesReload by remember { mutableIntStateOf(0) }
    var settingsView by remember { mutableStateOf<SettingsView>(SettingsView.Loading) }
    var settingsMessage by remember { mutableStateOf<String?>(null) }
    var settingsReload by remember { mutableIntStateOf(0) }
    var linkChecks by remember { mutableStateOf<LinkChecks?>(null) }
    var linkBusy by remember { mutableStateOf(false) }
    var linkReload by remember { mutableIntStateOf(0) }
    // The step the user was last sent away to do, to notice when they come back without it done.
    var linkTried by remember { mutableStateOf<LinkStep?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(hasAccess, rescanCount) {
        if (hasAccess) {
            val (found, note) = withContext(Dispatchers.IO) {
                val roots = LogoIndex.searchRoots(Storage.volumeRoots(context))
                val files = LogoIndex.find(roots, catalog)
                val images = files.mapNotNull { (id, file) ->
                    LogoRenderer.render(file, 480, 200)?.let { id to it.asImageBitmap() }
                }.toMap()
                val text = when {
                    roots.isEmpty() -> "Logos: none. No theme or icons folder was found on this device."
                    files.isEmpty() -> "Logos: none found in " + roots.joinToString(", ") { it.path }
                    images.size < files.size -> "Logos: ${images.size} shown, ${files.size - images.size} could not be drawn."
                    else -> "Logos: ${images.size} found."
                }
                images to text
            }
            logos = found
            logoNote = note
            logosLoaded = true
        }
    }

    // Choices already made inside ES-DE, used when the user has not picked in Loadout.
    var adopted by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(hasAccess, volume, resumeCount) {
        if (hasAccess) {
            val recipes = catalog.systems.map { it to volume?.card?.folderFor(it.id)?.name }
            adopted = withContext(Dispatchers.IO) { EsdeHookup.adopt(context, recipes) }
        }
    }

    fun chosenEmulator(recipe: SystemRecipe): Emulator {
        val name = choices[recipe.id] ?: Prefs.loadEmulatorChoice(context, recipe.id) ?: adopted[recipe.id]
        return (listOf(recipe.emulator) + recipe.alternates).firstOrNull { it.name == name } ?: recipe.emulator
    }

    fun toggle(id: String) {
        val current = selected ?: emptySet()
        val next = if (id in current) current - id else current + id
        selected = next
        Prefs.saveSelection(context, next)
    }

    /**
     * Opens one of Android's settings pages in its own window, so Loadout stays as it was
     * underneath. highlight names the row to scroll to; Android versions that don't know the
     * hint ignore it.
     */
    fun openSettingsPage(action: String, highlight: String? = null) {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (highlight != null) intent.putExtra(":settings:fragment_args_key", highlight)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                // No settings app to open.
            }
        }
    }

    fun openNotificationSettings() {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        } catch (_: ActivityNotFoundException) {
            openSettingsPage(Settings.ACTION_SETTINGS)
        }
    }

    val notificationPrompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Android stops asking after a refusal, so fall back to the settings page.
        if (!granted) openNotificationSettings()
        linkReload += 1
    }

    /** Leaving Emulator settings closes the wireless debugging connection again. */
    fun leaveSettings() {
        scope.launch(Dispatchers.IO) { DebugLink.finish(context) }
        screen = Screen.Tools
    }

    fun backToSettings() {
        settingsView = SettingsView.Loading
        settingsMessage = null
        settingsReload += 1
        screen = Screen.Settings
    }

    BackHandler(enabled = screen != Screen.Detect) {
        val current = screen
        if (current == Screen.Settings || current == Screen.Bios) {
            leaveSettings()
            return@BackHandler
        }
        if (current == Screen.Link) {
            backToSettings()
            return@BackHandler
        }
        screen = when {
            current is Screen.Detail && current.fromReview -> Screen.Review
            current == Screen.Esde || current == Screen.Drivers || current == Screen.Updates -> Screen.Tools
            current == Screen.Tools -> Screen.Review
            current is Screen.Detail || current == Screen.Review -> Screen.Systems
            else -> Screen.Detect
        }
    }

    val chosen = selected ?: emptySet()
    when (val current = screen) {
        Screen.Detect -> DetectScreen(
            device = device,
            volume = volume,
            hasAccess = hasAccess,
            scanning = scanning,
            onGrantAccess = {
                try {
                    context.startActivity(Storage.accessIntent(context))
                } catch (_: ActivityNotFoundException) {
                    context.startActivity(Storage.fallbackAccessIntent())
                }
            },
            onRescan = { rescanCount += 1 },
            onContinue = {
                // Offer a theme only when the logo search has finished and found nothing.
                val offerTheme = hasAccess && logosLoaded && logos.isEmpty() &&
                    catalog.themes.isNotEmpty() && !themeSkipped
                screen = if (offerTheme) Screen.Theme else Screen.Systems
            },
        )

        Screen.Theme -> ThemeScreen(
            themes = catalog.themes,
            state = ThemeInstaller.state.value,
            onPick = { option ->
                ThemeInstaller.install(context, option) {
                    Prefs.saveTheme(context, option.repo.substringAfter('/'))
                    rescanCount += 1
                }
            },
            onContinue = {
                themeSkipped = true
                screen = Screen.Systems
            },
        )

        Screen.Systems -> SystemsScreen(
            catalog = catalog,
            scan = volume?.card,
            selected = chosen,
            logos = logos,
            logoNote = logoNote,
            onGetLogos = if (hasAccess && logosLoaded && logos.isEmpty() && catalog.themes.isNotEmpty()) {
                { screen = Screen.Theme }
            } else {
                null
            },
            onToggle = { toggle(it) },
            onDetails = { screen = Screen.Detail(it, fromReview = false) },
            onContinue = {
                Prefs.saveSelection(context, chosen)
                screen = Screen.Review
            },
        )

        is Screen.Detail -> {
            val recipe = catalog.byId(current.systemId)
            if (recipe == null) {
                screen = Screen.Systems
            } else {
                val emulator = chosenEmulator(recipe)
                LaunchedEffect(recipe.id, emulator.name, resumeCount) {
                    InstallManager.refresh(context, emulator)
                }
                var removalStep by remember(recipe.id) { mutableStateOf<Removal>(Removal.None) }
                val installedNow = InstallManager.states[emulator.name] is InstallState.Installed
                // The same app often serves several systems, and is only offered for removal once none use it.
                val shared = catalog.systems.any {
                    it.id != recipe.id && it.id in chosen &&
                        AppMatcher.baseName(chosenEmulator(it).name) == AppMatcher.baseName(emulator.name)
                }
                val removal = when {
                    removalStep != Removal.None -> removalStep
                    recipe.id !in chosen && installedNow && !shared -> Removal.Offer
                    else -> Removal.None
                }
                DetailScreen(
                    recipe = recipe,
                    scan = volume?.card,
                    device = device,
                    on = recipe.id in chosen,
                    chosen = emulator,
                    onChoose = { picked ->
                        choices[recipe.id] = picked.name
                        Prefs.saveEmulatorChoice(context, recipe.id, picked.name)
                    },
                    installState = InstallManager.states[emulator.name] ?: InstallState.Idle,
                    notice = InstallManager.notices[emulator.name],
                    onInstall = { InstallManager.install(context, emulator) },
                    onAllowInstalls = {
                        try {
                            context.startActivity(InstallManager.permissionIntent(context))
                        } catch (_: ActivityNotFoundException) {
                            // No such settings page on this device. Android will ask during the install instead.
                        }
                    },
                    onCancelInstall = { InstallManager.cancel(context, emulator) },
                    onOpenPage = { url ->
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (_: ActivityNotFoundException) {
                            // No browser on this device.
                        }
                    },
                    onToggle = { toggle(recipe.id) },
                    removal = removal,
                    onUninstall = {
                        scope.launch {
                            removalStep = withContext(Dispatchers.IO) {
                                val found = InstallManager.findInstalled(context, emulator)
                                if (found == null) {
                                    Removal.None
                                } else {
                                    val folder = File(Environment.getExternalStorageDirectory(), "Android/data/${found.packageId}/files")
                                    Removal.Confirm(found.packageId, folder.path, Keeper.measure(folder))
                                }
                            }
                        }
                    },
                    onConfirmUninstall = {
                        val step = removalStep
                        if (step is Removal.Confirm) {
                            scope.launch {
                                removalStep = Removal.Working
                                val problem = withContext(Dispatchers.IO) {
                                    try {
                                        if (step.data != null && step.data.files > 0) {
                                            val kept = File(Environment.getExternalStorageDirectory(), "Loadout/Kept")
                                            Keeper.keep(File(step.folder), kept, AppMatcher.baseName(emulator.name))
                                        }
                                        null
                                    } catch (error: Exception) {
                                        "Loadout couldn't copy the folder: ${error.message ?: "unknown error"}"
                                    }
                                }
                                if (problem != null) {
                                    removalStep = Removal.Problem(problem)
                                } else {
                                    removalStep = Removal.None
                                    try {
                                        context.startActivity(InstallManager.uninstallIntent(step.packageId))
                                    } catch (_: ActivityNotFoundException) {
                                        removalStep = Removal.Problem("Android has no uninstall page on this device.")
                                    }
                                }
                            }
                        }
                    },
                    onCancelUninstall = { removalStep = Removal.None },
                    onBack = { screen = if (current.fromReview) Screen.Review else Screen.Systems },

                )
            }
        }

        Screen.Review -> {
            LaunchedEffect(chosen, resumeCount) {
                catalog.systems.filter { it.id in chosen }.forEach { InstallManager.refresh(context, chosenEmulator(it)) }
            }
            ReviewScreen(
                catalog = catalog,
                volume = volume,
                selected = chosen,
                installStates = InstallManager.states,
                emulatorFor = { chosenEmulator(it) },
                onOpen = { screen = Screen.Detail(it, fromReview = true) },
                onFoldersCreated = { rescanCount += 1 },
                onTools = {
                    toolsMessage = null
                    screen = Screen.Tools
                },
                onBack = { screen = Screen.Systems },
            )
        }

        Screen.Esde -> {
            val picks = catalog.systems.filter { it.id in chosen }.map { recipe ->
                val emulator = chosenEmulator(recipe)
                EsdePick(
                    recipe = recipe,
                    emulator = emulator,
                    folderName = volume?.card?.folderFor(recipe.id)?.name,
                    installedPackage = Prefs.loadPackageId(context, emulator.name),
                )
            }
            LaunchedEffect(esdeReload, resumeCount) {
                esdeView = withContext(Dispatchers.IO) { EsdeHookup.load(context, picks) }
            }
            EsdeScreen(
                view = esdeView,
                message = esdeMessage,
                onApply = { rows ->
                    scope.launch {
                        val failed = withContext(Dispatchers.IO) { EsdeHookup.apply(rows) }
                        esdeMessage = if (failed.isEmpty()) {
                            "Done. ${rows.size} changed. Fully close and reopen ES-DE to check."
                        } else {
                            "${rows.size - failed.size} changed, ${failed.size} could not be written."
                        }
                        esdeReload += 1
                    }
                },
                onUseTheme = { folder ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { EsdeHookup.applyTheme(context, folder) }
                        esdeMessage = if (ok) {
                            "ES-DE will use the downloaded theme next time it opens."
                        } else {
                            "Loadout couldn't change the theme. Pick it in ES-DE under UI Settings."
                        }
                        esdeReload += 1
                    }
                },
                onBack = { screen = Screen.Tools },
            )
        }

        Screen.Tools -> {
            LaunchedEffect(toolsReload, volume) {
                savedSetups = withContext(Dispatchers.IO) { SetupFiles.find(Storage.volumeRoots(context)) }
            }
            val mine = savedSetups.firstOrNull { it.second.profile == device.profileId }?.second
            val steps = listOf<Triple<String, String, () -> Unit>>(
                Triple("Set up ES-DE", "point ES-DE at your emulators") {
                    esdeView = EsdeView.Loading
                    esdeMessage = null
                    screen = Screen.Esde
                },
                Triple("BIOS files", "find them and put them in place") {
                    biosView = BiosView.Loading
                    biosMessage = null
                    screen = Screen.Bios
                },
                Triple("Emulator settings", "apply Loadout's tuned settings") {
                    settingsView = SettingsView.Loading
                    settingsMessage = null
                    screen = Screen.Settings
                },
                Triple("Graphics drivers", "download drivers for this device's chip") {
                    driversView = DriversView.Loading
                    driversMessage = null
                    screen = Screen.Drivers
                },
                Triple("Updates", "check your emulators for new releases") {
                    updatesView = UpdatesView.Loading
                    screen = Screen.Updates
                },
                Triple(
                    "RetroArch hotkeys",
                    if (hotkeysOn) "on · Select + Start quits, R1 saves, L1 loads · A to turn off" else "off · your own hotkeys are kept · A to turn on",
                ) {
                    hotkeysOn = !hotkeysOn
                    Prefs.saveOption(context, "hotkeys", if (hotkeysOn) "on" else "off")
                    toolsMessage = "Hotkeys ${if (hotkeysOn) "on" else "off"}. Open Emulator settings to see and apply the change."
                },
                Triple(
                    "RetroArch CRT shader",
                    if (shaderOn) "on · A to turn off" else "off · A to turn on",
                ) {
                    shaderOn = !shaderOn
                    Prefs.saveOption(context, "shader", if (shaderOn) "on" else "off")
                    toolsMessage = if (shaderOn) {
                        "CRT shader on. RetroArch needs its slang shaders first: Main Menu, Online Updater, Update Slang Shaders. Then open Emulator settings to apply."
                    } else {
                        "CRT shader off. Open Emulator settings to apply."
                    }
                },
                Triple(
                    "Save this setup",
                    if (mine != null) "saved ${mine.savedOn} · A to save again" else "write it to the card for another device",
                ) {
                    val root = volume?.root ?: Environment.getExternalStorageDirectory()
                    val setup = SetupFile(
                        device = device.displayName,
                        profile = device.profileId,
                        savedOn = java.time.LocalDate.now().toString(),
                        systems = catalog.systems.filter { it.id in chosen }.map { it.id },
                        emulators = catalog.systems.filter { it.id in chosen }.associate { it.id to chosenEmulator(it).name },
                        options = mapOf("shader" to if (shaderOn) "on" else "off", "hotkeys" to if (hotkeysOn) "on" else "off"),
                    )
                    scope.launch {
                        toolsMessage = withContext(Dispatchers.IO) {
                            try {
                                "Saved to ${SetupFiles.write(root, setup).path}. Games, saves and settings files are not in it."
                            } catch (_: Exception) {
                                "Loadout couldn't write to ${root.path}. The card may be read-only."
                            }
                        }
                        toolsReload += 1
                    }
                },
            ) + savedSetups.filter { it.second.profile != device.profileId }.map { (_, setup) ->
                Triple<String, String, () -> Unit>(
                    "Use the ${setup.device} setup",
                    "${setup.systems.size} systems · saved ${setup.savedOn}",
                ) {
                    val next = setup.systems.filter { catalog.byId(it) != null }.toSet()
                    selected = next
                    Prefs.saveSelection(context, next)
                    for ((id, name) in setup.emulators) {
                        val recipe = catalog.byId(id) ?: continue
                        if ((listOf(recipe.emulator) + recipe.alternates).none { it.name == name }) continue
                        choices[id] = name
                        Prefs.saveEmulatorChoice(context, id, name)
                    }
                    setup.options["shader"]?.let {
                        shaderOn = it == "on"
                        Prefs.saveOption(context, "shader", it)
                    }
                    setup.options["hotkeys"]?.let {
                        hotkeysOn = it != "off"
                        Prefs.saveOption(context, "hotkeys", it)
                    }
                    toolsMessage = "Now using the ${setup.device} setup: ${next.size} systems. Go back to Your setup to install what's missing."
                }
            }
            ToolsScreen(tools = steps, message = toolsMessage, onBack = { screen = Screen.Review })
        }

        Screen.Drivers -> {
            LaunchedEffect(driversReload) {
                driversView = withContext(Dispatchers.IO) { Drivers.load(context) }
            }
            DriversScreen(
                view = driversView,
                message = driversMessage,
                working = driversWorking,
                onDownload = { row ->
                    driversWorking = row.tag
                    scope.launch {
                        val failed = withContext(Dispatchers.IO) { Drivers.download(row) }
                        driversMessage = if (failed.isEmpty()) {
                            "Saved ${row.files.size} ${if (row.files.size == 1) "file" else "files"} to ${Drivers.folder().path}. Import it in the emulator's driver setting."
                        } else {
                            "${failed.size} of ${row.files.size} files could not be downloaded. Try again."
                        }
                        driversWorking = null
                        driversReload += 1
                    }
                },
                onBack = { screen = Screen.Tools },
            )
        }

        Screen.Updates -> {
            val emulators = catalog.systems.filter { it.id in chosen }.map { chosenEmulator(it) }
            // Coming back from Android's install prompt counts as a resume, which rechecks.
            // How many emulators are at rest. It changes each time a check or an install finishes,
            // which is when the list has to be read again: Android reports an install as done a
            // moment after its prompt closes.
            val settled = emulators.count {
                val state = InstallManager.states[it.name]
                state?.busy != true && state != InstallState.WaitingForApproval
            }
            LaunchedEffect(updatesReload, resumeCount, settled) {
                InstallManager.permissionGranted(context, emulators)
                updatesView = withContext(Dispatchers.IO) { Updates.load(context, emulators) }
            }
            UpdatesScreen(
                view = updatesView,
                installStates = InstallManager.states,
                notices = InstallManager.notices,
                onUpdate = { rows -> InstallManager.installAll(context, rows.map { it.emulator }) },
                onAllowInstalls = {
                    try {
                        context.startActivity(InstallManager.permissionIntent(context))
                    } catch (_: ActivityNotFoundException) {
                        openSettingsPage(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    }
                },
                onBack = { screen = Screen.Tools },
            )
        }

        Screen.Bios -> {
            val picks = catalog.systems.filter { it.id in chosen }.map { it to chosenEmulator(it) }
            LaunchedEffect(biosReload, resumeCount) {
                biosView = withContext(Dispatchers.IO) { BiosHookup.load(context, picks, volume) }
            }
            BiosScreen(
                view = biosView,
                message = biosMessage,
                onApply = { rows ->
                    scope.launch {
                        val files = rows.sumOf { it.copies.size }
                        val failed = withContext(Dispatchers.IO) { BiosHookup.apply(rows) }
                        val done = files - failed.size
                        biosMessage = if (failed.isEmpty()) {
                            "Done. $done ${if (done == 1) "file" else "files"} copied. The originals are where they were."
                        } else {
                            "$done copied, ${failed.size} not copied. Nothing was replaced."
                        }
                        biosReload += 1
                    }
                },
                onBack = { leaveSettings() },
            )
        }

        Screen.Settings -> {
            LaunchedEffect(settingsReload, resumeCount) {
                settingsView = withContext(Dispatchers.IO) { SettingsHookup.load(context, catalog, device) }
            }
            SettingsScreen(
                view = settingsView,
                message = settingsMessage,
                onApply = { rows ->
                    scope.launch {
                        val files = rows.sumOf { it.files.size }
                        val failed = withContext(Dispatchers.IO) { SettingsHookup.apply(rows) }
                        val done = files - failed.size
                        settingsMessage = if (failed.isEmpty()) {
                            "Done. $done ${if (done == 1) "file" else "files"} updated. Each original is saved beside it as .loadout-backup."
                        } else {
                            "$done updated, ${failed.size} not written. A file that changed since Loadout compared it is skipped; try again."
                        }
                        settingsReload += 1
                    }
                },
                onSetUpLink = {
                    linkChecks = null
                    linkReload += 1
                    screen = Screen.Link
                },
                onBack = { leaveSettings() },
            )
        }

        Screen.Link -> {
            val pairState = DebugLink.pairing.value
            LaunchedEffect(resumeCount) { GuideNotice.clear(context) }
            LaunchedEffect(linkReload, resumeCount, pairState) {
                linkBusy = true
                linkChecks = withContext(Dispatchers.IO) {
                    var checks = DebugLink.checks(context)
                    val canConnect = checks.developer && checks.wifi && checks.wireless != false &&
                        checks.paired && !checks.connected
                    if (canConnect) {
                        val error = when (val result = DebugLink.connect(context)) {
                            LinkResult.Ready -> null
                            LinkResult.NeedsPairing -> {
                                // Android has forgotten Loadout, so the guide goes back to pairing.
                                DebugLink.markPaired(context, false)
                                null
                            }
                            LinkResult.NotFound ->
                                "Loadout couldn't find wireless debugging. Check it is switched on in Developer options, then try again."
                            is LinkResult.Failed -> "That didn't connect: ${result.message}"
                        }
                        checks = DebugLink.checks(context, error)
                    }
                    checks
                }
                linkBusy = false
            }
            LinkScreen(
                checks = linkChecks,
                pairState = pairState,
                busy = linkBusy,
                canToggle = DebugLink.canToggleWireless(context),
                notDoneYet = linkChecks?.let { LinkSteps.next(it) } == linkTried && linkTried != null,
                onAction = { step ->
                    linkTried = step.takeIf { it == LinkStep.DEVELOPER || it == LinkStep.WIFI || it == LinkStep.WIRELESS }
                    when (step) {
                        LinkStep.DEVELOPER -> {
                            GuideNotice.show(
                                context,
                                "Loadout setup: Developer options",
                                "Find \"Build number\" and tap it 7 times, until Android says you are a developer. It may be inside \"Software information\". Then tap here to go back to Loadout.",
                            )
                            openSettingsPage(Settings.ACTION_DEVICE_INFO_SETTINGS, highlight = "build_number")
                        }
                        LinkStep.WIFI -> {
                            GuideNotice.show(
                                context,
                                "Loadout setup: Wi-Fi",
                                "Connect to your Wi-Fi network. Then tap here to go back to Loadout.",
                            )
                            openSettingsPage(Settings.ACTION_WIFI_SETTINGS)
                        }
                        LinkStep.WIRELESS -> {
                            if (DebugLink.canToggleWireless(context)) {
                                DebugLink.setWirelessDebugging(context, true)
                                linkReload += 1
                            } else {
                                DebugLink.ownsWireless = true
                                GuideNotice.show(
                                    context,
                                    "Loadout setup: Wireless debugging",
                                    "Switch on \"Wireless debugging\". If Android asks, tick \"Always allow on this network\" and tap Allow. Then tap here to go back to Loadout.",
                                )
                                openSettingsPage(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, highlight = "toggle_adb_wireless")
                            }
                        }
                        LinkStep.NOTIFICATIONS -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openNotificationSettings()
                            }
                        }
                        LinkStep.PAIR -> {
                            DebugLink.ownsWireless = true
                            PairingService.start(context)
                            openSettingsPage(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, highlight = "toggle_adb_wireless")
                        }
                        LinkStep.CONNECT -> linkReload += 1
                        LinkStep.DONE -> backToSettings()
                    }
                },
                onRefresh = { linkReload += 1 },
                onBack = { backToSettings() },
            )
        }
    }
}
