package app.loadout.ui

import androidx.compose.ui.unit.dp
import app.loadout.storage.PickRow
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import app.loadout.install.BackupPlace
import app.loadout.storage.ZippedBackup
import app.loadout.storage.BackupArchive
import app.loadout.storage.CardStatus
import app.loadout.storage.CardShare
import app.loadout.storage.CardCopy
import androidx.core.content.FileProvider
import android.content.ClipData
import app.loadout.storage.RestoreStatus
import app.loadout.storage.Walks
import app.loadout.storage.WalkStep
import app.loadout.install.WalkOutcome
import app.loadout.install.WalkHookup
import app.loadout.install.ApplyPlan
import android.os.SystemClock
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
import app.loadout.install.BackupHookup
import app.loadout.install.CoreInstall
import app.loadout.install.BackupView
import app.loadout.install.BiosHookup
import app.loadout.install.BiosView
import app.loadout.install.Drivers
import app.loadout.install.DriversView
import app.loadout.install.EsdeHookup
import app.loadout.install.EsdeView
import app.loadout.install.InstallManager
import app.loadout.install.InstallState
import app.loadout.install.RestoreView
import app.loadout.install.RetroArchHookup
import app.loadout.install.RetroArchView
import app.loadout.install.SettingsHookup
import app.loadout.install.ShaderSetup
import app.loadout.install.OverlaySetup
import app.loadout.install.SettingsView
import app.loadout.install.Updates
import androidx.core.app.NotificationManagerCompat
import app.loadout.install.UpdateStatus
import app.loadout.install.UpdateWatch
import app.loadout.install.UpdatesView
import app.loadout.storage.BackupKind
import app.loadout.storage.BackupPlanner
import app.loadout.storage.Backups
import app.loadout.storage.EsdePick
import app.loadout.storage.FoundBackup
import app.loadout.storage.Keeper
import app.loadout.storage.Prefs
import app.loadout.storage.RestorePlanner
import app.loadout.storage.RetroArchHotkeys
import app.loadout.storage.RetroArchLook
import app.loadout.storage.SetupFile
import app.loadout.storage.ShaderPresets
import app.loadout.storage.OverlayPresets
import app.loadout.storage.SetupFiles
import app.loadout.storage.Storage
import app.loadout.storage.VolumeScan
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Screen {
    data object Detect : Screen
    data object Systems : Screen
    data class Detail(val systemId: String, val fromReview: Boolean) : Screen
    data object Review : Screen
    data object Apps : Screen
    data class Extra(val appId: String) : Screen
    data object Esde : Screen
    data object Bios : Screen
    data object Tools : Screen
    data object Drivers : Screen
    data object Updates : Screen
    data object Settings : Screen
    data object Backup : Screen
    data object Hotkeys : Screen
    data object Look : Screen
    data object Shaders : Screen
    data object Overlays : Screen
    data class Restore(val backup: FoundBackup) : Screen
    data object Link : Screen
    data object Walk : Screen
}

/** Where the walkthrough's place is kept between runs of the app. */
private const val WALK_PLACE = "walk"
private const val WALK_FRESH = "walk-fresh"
private const val WALK_BY_HAND = "walk-by-hand"

/** Where the other apps in the setup (PC game launchers, tools) are kept, one id per line. */
private const val EXTRAS = "extras"

@Composable
fun LoadoutApp(
    catalog: Catalog,
    resumeCount: Int,
    crashReport: String?,
    onCrashSeen: () -> Unit,
    openRequest: Pair<String, Int>? = null,
) {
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
    var extras by remember {
        mutableStateOf(Prefs.loadOption(context, EXTRAS)?.split("\n")?.filter { it.isNotBlank() }?.toSet() ?: emptySet())
    }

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
    // A picture of each console, shipped inside the app. Empty for the moment it takes to read them.
    var photos by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var esdeView by remember { mutableStateOf<EsdeView>(EsdeView.Loading) }
    var esdeMessage by remember { mutableStateOf<String?>(null) }
    var esdeReload by remember { mutableIntStateOf(0) }
    var biosView by remember { mutableStateOf<BiosView>(BiosView.Loading) }
    var biosMessage by remember { mutableStateOf<String?>(null) }
    var biosReload by remember { mutableIntStateOf(0) }
    var toolsMessage by remember { mutableStateOf<String?>(null) }
    var coresWorking by remember { mutableStateOf(false) }
    var toolsReload by remember { mutableIntStateOf(0) }
    var savedSetups by remember { mutableStateOf<List<Pair<File, SetupFile>>>(emptyList()) }
    var shaderSetup by remember { mutableStateOf<ShaderSetup?>(null) }
    var overlaySetup by remember { mutableStateOf<OverlaySetup?>(null) }
    var raView by remember { mutableStateOf<RetroArchView>(RetroArchView.Loading) }
    var raMessage by remember { mutableStateOf<String?>(null) }
    var raReload by remember { mutableIntStateOf(0) }
    // What the user has picked on the hotkeys or menu look screen and not yet applied.
    var raPicks by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var driversView by remember { mutableStateOf<DriversView>(DriversView.Loading) }
    var driversMessage by remember { mutableStateOf<String?>(null) }
    var driversWorking by remember { mutableStateOf<String?>(null) }
    var driversReload by remember { mutableIntStateOf(0) }
    var updatesView by remember { mutableStateOf<UpdatesView>(UpdatesView.Loading) }
    var updatesReload by remember { mutableIntStateOf(0) }
    // What the last look for updates found, for the count in the sidebar.
    var updateTally by remember { mutableStateOf(UpdateWatch.tally(context)) }
    var updateNotify by remember { mutableStateOf(UpdateWatch.notifying(context)) }
    var settingsView by remember { mutableStateOf<SettingsView>(SettingsView.Loading) }
    var settingsMessage by remember { mutableStateOf<String?>(null) }
    var settingsReload by remember { mutableIntStateOf(0) }
    var backupView by remember { mutableStateOf<BackupView>(BackupView.Loading) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var backupReload by remember { mutableIntStateOf(0) }
    var backupPlace by remember { mutableIntStateOf(0) }
    // Everything else in an emulator's folder can be very large, so it starts left out.
    var backupOff by remember { mutableStateOf(setOf(BackupKind.OTHER.id)) }
    // Single emulators, or BIOS files, left out of a kind that is otherwise included.
    var backupOffParts by remember { mutableStateOf(emptySet<String>()) }
    var backupWorking by remember { mutableStateOf<String?>(null) }
    // The PS2 memory cards that could be copied between ARMSX2 and NetherSX2. Null when that does not apply.
    var cardCopies by remember { mutableStateOf<List<CardCopy>?>(null) }
    var cardReload by remember { mutableIntStateOf(0) }
    var restoreView by remember { mutableStateOf<RestoreView>(RestoreView.Loading) }
    var restoreMessage by remember { mutableStateOf<String?>(null) }
    var restoreReload by remember { mutableIntStateOf(0) }
    var restoreReplace by remember { mutableStateOf(false) }
    // The guided setup: the step it is on, the furthest it has got, and what it is working with.
    var walkStep by remember { mutableStateOf(WalkStep.PERMISSIONS) }
    var walkReached by remember { mutableStateOf(WalkStep.PERMISSIONS) }
    var walkOptions by remember { mutableStateOf<List<WalkOption>>(emptyList()) }
    var walkZips by remember { mutableStateOf<List<ZippedBackup>>(emptyList()) }
    var walkPicked by remember { mutableIntStateOf(0) }
    var walkBackup by remember { mutableStateOf<FoundBackup?>(null) }
    var walkOffKinds by remember { mutableStateOf(setOf(BackupKind.OTHER.id)) }
    // The apps ticked on the setup step. Null until the user changes one, so the ticks follow the setup picked.
    var walkApps by remember { mutableStateOf<Set<String>?>(null) }
    var walkReplace by remember { mutableStateOf(false) }
    var walkRestore by remember { mutableStateOf<RestoreView>(RestoreView.Loading) }
    var walkPlan by remember { mutableStateOf<ApplyPlan?>(null) }
    var walkOff by remember { mutableStateOf(emptySet<String>()) }
    var walkWorking by remember { mutableStateOf<String?>(null) }
    var walkMessage by remember { mutableStateOf<String?>(null) }
    var walkReload by remember { mutableIntStateOf(0) }
    var walkInstallStarted by remember { mutableStateOf(false) }
    // The user chose to set up without wireless debugging, allowing each thing in Android's settings.
    var walkByHand by remember { mutableStateOf(Prefs.loadOption(context, WALK_BY_HAND) == "1") }
    // How wireless debugging stands right now, looked at every moment or two so the sidebar is never out of date.
    var linkState by remember { mutableStateOf(LinkState.NONE) }
    LaunchedEffect(Unit) {
        while (true) {
            linkState = withContext(Dispatchers.IO) {
                when {
                    DebugLink.isConnected(context) -> LinkState.CONNECTED
                    DebugLink.wasPaired(context) -> LinkState.PAIRED
                    else -> LinkState.NONE
                }
            }
            delay(1500)
        }
    }
    // The emulators this walkthrough installed, kept so a resumed one still knows.
    var walkFresh by remember { mutableStateOf(Prefs.loadOption(context, WALK_FRESH)?.split("\n")?.filter { it.isNotBlank() }?.toSet().orEmpty()) }
    // How long each step has taken, so the last screen can say where the time went.
    var walkSpent by remember { mutableStateOf<Map<WalkStep, Long>>(emptyMap()) }
    var walkEnteredAt by remember { mutableStateOf(0L) }
    var walkOutcome by remember { mutableStateOf<WalkOutcome?>(null) }
    // The screen the wireless debugging guide was opened from, and goes back to.
    var linkReturn by remember { mutableStateOf<Screen>(Screen.Settings) }
    var linkChecks by remember { mutableStateOf<LinkChecks?>(null) }
    var linkBusy by remember { mutableStateOf(false) }
    var linkReload by remember { mutableIntStateOf(0) }
    // The step the user was last sent away to do, to notice when they come back without it done.
    var linkTried by remember { mutableStateOf<LinkStep?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        photos = withContext(Dispatchers.IO) {
            catalog.systems.mapNotNull { recipe ->
                try {
                    context.assets.open("consoles/${recipe.id}.jpg").use { BitmapFactory.decodeStream(it) }
                        ?.let { recipe.id to it.asImageBitmap() }
                } catch (_: Exception) {
                    // A system without a picture falls back to its plain icon.
                    null
                }
            }.toMap()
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

    /** Adds one of the other apps (a PC game launcher, a tool) to the setup, or takes it out. */
    fun toggleExtra(id: String) {
        extras = if (id in extras) extras - id else extras + id
        Prefs.saveOption(context, EXTRAS, extras.joinToString("\n"))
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

    val updateNoticePrompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            UpdateWatch.setNotifying(context, true)
            updateNotify = true
        } else {
            // Android stops asking after a refusal, so the switch stays off and its settings page opens.
            openNotificationSettings()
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
        screen = Screen.Review
    }

    /** Leaves the wireless debugging guide for the screen it was opened from, which looks again. */
    fun backToSettings() {
        when (val origin = linkReturn) {
            Screen.Backup -> {
                backupView = BackupView.Loading
                backupMessage = null
                backupReload += 1
                screen = Screen.Backup
            }
            is Screen.Restore -> {
                restoreView = RestoreView.Loading
                restoreMessage = null
                restoreReload += 1
                screen = origin
            }
            Screen.Hotkeys, Screen.Look, Screen.Shaders, Screen.Overlays -> {
                raView = RetroArchView.Loading
                raMessage = null
                raReload += 1
                screen = origin
            }
            Screen.Walk -> screen = Screen.Walk
            else -> {
                settingsView = SettingsView.Loading
                settingsMessage = null
                settingsReload += 1
                screen = Screen.Settings
            }
        }
        linkReturn = Screen.Settings
    }

    fun openLinkGuide(from: Screen) {
        linkReturn = from
        linkChecks = null
        linkReload += 1
        screen = Screen.Link
    }

    /** Opens one of RetroArch's screens, starting from what RetroArch has now. */
    fun openRetroArch(target: Screen) {
        raView = RetroArchView.Loading
        raMessage = null
        raPicks = emptyMap()
        raReload += 1
        screen = target
    }

    fun leaveRetroArch() {
        scope.launch(Dispatchers.IO) { DebugLink.finish(context) }
        screen = Screen.Tools
    }

    fun openBackup() {
        backupView = BackupView.Loading
        backupReload += 1
        screen = Screen.Backup
    }

    /** Takes up a saved setup: its systems, and the emulator it used for each. Returns how many systems. */
    fun useSetup(setup: SetupFile): Int {
        val next = setup.systems.filter { catalog.byId(it) != null }.toSet()
        selected = next
        Prefs.saveSelection(context, next)
        for ((id, name) in setup.emulators) {
            val recipe = catalog.byId(id) ?: continue
            if ((listOf(recipe.emulator) + recipe.alternates).none { it.name == name }) continue
            choices[id] = name
            Prefs.saveEmulatorChoice(context, id, name)
        }
        extras = setup.apps.filter { catalog.appById(it) != null }.toSet()
        Prefs.saveOption(context, EXTRAS, extras.joinToString("\n"))
        return next.size
    }

    /** This device's setup as it stands, to save for another device. */
    fun currentSetup(): SetupFile {
        val systems = catalog.systems.filter { it.id in (selected ?: emptySet()) }
        return SetupFile(
            device = device.displayName,
            profile = device.profileId,
            savedOn = java.time.LocalDate.now().toString(),
            systems = systems.map { it.id },
            emulators = systems.associate { it.id to chosenEmulator(it).name },
            apps = catalog.apps.filter { it.id in extras }.map { it.id },
        )
    }

    /** Moves the walkthrough to a step, counting the time the last one took and remembering the place. */
    fun walkGo(step: WalkStep) {
        val now = SystemClock.elapsedRealtime()
        walkSpent = Walks.addTime(walkSpent, walkStep, now - walkEnteredAt)
        walkEnteredAt = now
        walkStep = step
        if (step.ordinal > walkReached.ordinal) walkReached = step
        walkMessage = null
        // A finished walkthrough is not offered again as one to pick up.
        Prefs.saveOption(context, WALK_PLACE, if (step == WalkStep.FINISH) "" else Walks.encode(step, walkBackup?.dir?.path))
    }

    /** Starts the walkthrough, or picks it up where it was left. */
    fun startWalk() {
        val saved = Walks.decode(Prefs.loadOption(context, WALK_PLACE))
        val paired = DebugLink.wasPaired(context)
        // Installs go through wireless debugging on a paired device, so they need no permission of their own.
        val ready = Storage.hasAccess() && (InstallManager.canInstallApps(context) || paired)
        val step = when {
            !ready -> WalkStep.PERMISSIONS
            saved != null -> saved.first
            // Ready, but never offered wireless debugging: the first step offers it.
            paired || walkByHand -> WalkStep.SETUP
            else -> WalkStep.PERMISSIONS
        }
        walkStep = step
        walkReached = step
        walkBackup = null
        walkRestore = RestoreView.Loading
        walkPlan = null
        walkOutcome = null
        walkWorking = null
        walkMessage = null
        walkInstallStarted = false
        walkSpent = emptyMap()
        walkEnteredAt = SystemClock.elapsedRealtime()
        // The backup it was working from is found again by its folder.
        val folder = saved?.second
        if (folder != null) {
            scope.launch {
                val found = withContext(Dispatchers.IO) { Backups.find(Storage.volumeRoots(context)).firstOrNull { it.dir.path == folder } }
                walkBackup = found
                walkReplace = found != null && found.manifest.profile != device.profileId
            }
        }
        screen = Screen.Walk
    }

    /** Offers a zip file to the apps that can send or store one, the way other apps share a file. */
    fun sendFile(file: File): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The chooser passes the permission on to the app that is picked.
        send.clipData = ClipData.newRawUri(file.name, uri)
        context.startActivity(Intent.createChooser(send, "Send ${file.name}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: Exception) {
        false
    }

    /** Runs one piece of work on a backup with the screen showing it, then looks at the backups again. */
    fun manageBackup(starting: String, work: suspend () -> String) {
        if (backupWorking != null) return
        backupWorking = starting
        backupMessage = null
        scope.launch {
            backupMessage = try {
                work()
            } catch (error: Exception) {
                "That didn't work: ${Backups.why(error)}."
            }
            // Only the list of backups changed, so only that is read again: the screen shows
            // the result at once, without the wait of looking through every emulator's folder.
            val shown = backupView
            if (shown is BackupView.Ready) {
                backupView = withContext(Dispatchers.IO) {
                    BackupView.Ready(shown.plan, shown.bios, shown.places, Backups.find(Storage.volumeRoots(context)), shown.linked, BackupHookup.zips(context))
                }
            } else {
                backupReload += 1
            }
            backupWorking = null
        }
    }

    fun placeText(place: BackupPlace): String = if (place.removable) "the card" else "this handheld"

    val backupActions = BackupActions(
        onCopy = { backup, place ->
            val bytes = backup.manifest.entries.sumOf { it.bytes }
            if (bytes + 50_000_000L > place.free) {
                backupMessage = "There isn't room on ${placeText(place)} for this backup. It needs ${sizeText(bytes)}."
            } else {
                manageBackup("Copying to ${placeText(place)}…") {
                    val result = withContext(Dispatchers.IO) {
                        BackupArchive.copy(backup, place.root) { done -> if (done % 10 == 0) scope.launch { backupWorking = "Copied $done files…" } }
                    }
                    if (result.failed.isEmpty()) {
                        "Copied to ${result.dir.path}. The first one is still where it was."
                    } else {
                        "Copied to ${result.dir.path}, but ${result.failed.size} left out: ${Backups.names(result.failed)}."
                    }
                }
            }
        },
        onExport = { backup ->
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val bytes = backup.manifest.entries.sumOf { it.bytes }
            if (bytes + 50_000_000L > Environment.getExternalStorageDirectory().usableSpace) {
                backupMessage = "There isn't room on this handheld to pack this backup. It needs up to ${sizeText(bytes)}."
            } else {
                manageBackup("Packing the backup into one file…") {
                    val file = withContext(Dispatchers.IO) {
                        val setup = SetupFiles.find(Storage.volumeRoots(context)).firstOrNull { it.second.profile == backup.manifest.profile }?.first
                        BackupArchive.export(backup, setup, File(downloads, BackupArchive.fileName(backup))) { done ->
                            if (done % 10 == 0) scope.launch { backupWorking = "Packed $done files…" }
                        }
                    }
                    val sent = sendFile(file)
                    "Saved as Download/${file.name} (${sizeText(file.length())})." +
                        if (sent) " Pick where to send it. Put the file on another device and Loadout will find it." else " Android has no app here to send it with."
                }
            }
        },
        onDelete = { backup ->
            manageBackup("Deleting…") {
                val name = backup.dir.name
                if (withContext(Dispatchers.IO) { BackupArchive.delete(backup) }) "Deleted the backup \"$name\"." else "Loadout couldn't delete \"$name\"."
            }
        },
        onUnpack = { zip, place ->
            if (zip.bytes + 50_000_000L > place.free) {
                backupMessage = "There isn't room on ${placeText(place)} to unpack this. It needs ${sizeText(zip.bytes)}."
            } else {
                manageBackup("Unpacking to ${placeText(place)}…") {
                    val result = withContext(Dispatchers.IO) {
                        BackupArchive.unpack(zip, place.root) { done -> if (done % 10 == 0) scope.launch { backupWorking = "Unpacked $done files…" } }
                    }
                    if (result.failed.isEmpty()) {
                        "Unpacked to ${result.dir.path}. It is in the list now, ready to restore."
                    } else {
                        "Unpacked to ${result.dir.path}, but ${result.failed.size} left out: ${Backups.names(result.failed)}."
                    }
                }
            }
        },
        onSend = { zip ->
            if (!sendFile(zip.file)) backupMessage = "Android has no app here to send it with."
        },
        onDeleteZip = { zip ->
            manageBackup("Deleting…") {
                val name = zip.file.name
                if (withContext(Dispatchers.IO) { BackupArchive.delete(zip) }) "Deleted $name." else "Loadout couldn't delete $name."
            }
        },
    )

    fun leaveWalk() {
        InstallManager.quiet = false
        scope.launch(Dispatchers.IO) { DebugLink.finish(context) }
        screen = if (walkStep == WalkStep.FINISH) Screen.Review else Screen.Detect
    }

    BackHandler(enabled = screen != Screen.Detect) {
        val current = screen
        // A copy that is under way finishes before the screen is left.
        if (backupWorking != null) return@BackHandler
        if (current == Screen.Walk) {
            if (walkWorking != null) return@BackHandler
            val before = walkStep.previous
            if (before == null || walkStep == WalkStep.FINISH) leaveWalk() else walkGo(before)
            return@BackHandler
        }
        if (current == Screen.Settings || current == Screen.Bios || current == Screen.Backup) {
            leaveSettings()
            return@BackHandler
        }
        if (current is Screen.Restore) {
            openBackup()
            return@BackHandler
        }
        if (current == Screen.Hotkeys || current == Screen.Look || current == Screen.Shaders || current == Screen.Overlays) {
            leaveRetroArch()
            return@BackHandler
        }
        if (current == Screen.Link) {
            backToSettings()
            return@BackHandler
        }
        screen = when {
            current is Screen.Detail && current.fromReview -> Screen.Review
            current is Screen.Extra -> Screen.Apps
            current == Screen.Esde || current == Screen.Drivers || current == Screen.Updates -> Screen.Review
            current == Screen.Tools -> Screen.Review
            current is Screen.Detail || current == Screen.Review -> Screen.Systems
            else -> Screen.Detect
        }
    }

    val chosen = selected ?: emptySet()

    fun sectionOf(shown: Screen): Section = when (shown) {
        Screen.Detect, Screen.Walk -> Section.DEVICE
        Screen.Systems -> Section.SYSTEMS
        is Screen.Detail -> if (shown.fromReview) Section.SETUP else Section.SYSTEMS
        Screen.Review -> Section.SETUP
        Screen.Apps, is Screen.Extra -> Section.APPS
        Screen.Esde -> Section.ESDE
        Screen.Bios -> Section.BIOS
        Screen.Settings -> Section.SETTINGS
        Screen.Backup, is Screen.Restore -> Section.BACKUP
        Screen.Drivers -> Section.DRIVERS
        Screen.Updates -> Section.UPDATES
        Screen.Tools, Screen.Hotkeys, Screen.Look, Screen.Shaders, Screen.Overlays -> Section.RETROARCH
        Screen.Link -> when (linkReturn) {
            Screen.Settings -> Section.SETTINGS
            Screen.Walk -> Section.DEVICE
            Screen.Hotkeys, Screen.Look, Screen.Shaders, Screen.Overlays -> Section.RETROARCH
            else -> Section.BACKUP
        }
    }

    fun open(section: Section) {
        // A copy that is under way finishes before the screen is left.
        if (backupWorking != null || section == sectionOf(screen)) return
        // These screens may hold the wireless debugging connection, which is closed on leaving.
        if (screen == Screen.Settings || screen == Screen.Bios || screen == Screen.Backup || screen is Screen.Restore ||
            screen == Screen.Hotkeys || screen == Screen.Look || screen == Screen.Shaders || screen == Screen.Overlays
        ) {
            scope.launch(Dispatchers.IO) { DebugLink.finish(context) }
        }
        when (section) {
            Section.DEVICE -> screen = Screen.Detect
            Section.SYSTEMS -> screen = Screen.Systems
            Section.SETUP -> {
                Prefs.saveSelection(context, chosen)
                screen = Screen.Review
            }
            Section.APPS -> screen = Screen.Apps
            Section.ESDE -> {
                esdeView = EsdeView.Loading
                esdeMessage = null
                screen = Screen.Esde
            }
            Section.BIOS -> {
                biosView = BiosView.Loading
                biosMessage = null
                screen = Screen.Bios
            }
            Section.SETTINGS -> {
                settingsView = SettingsView.Loading
                settingsMessage = null
                screen = Screen.Settings
            }
            Section.BACKUP -> {
                backupMessage = null
                openBackup()
            }
            Section.DRIVERS -> {
                driversView = DriversView.Loading
                driversMessage = null
                screen = Screen.Drivers
            }
            Section.UPDATES -> {
                updatesView = UpdatesView.Loading
                screen = Screen.Updates
            }
            Section.RETROARCH -> {
                toolsMessage = null
                screen = Screen.Tools
            }
        }
    }

    // The emulators this setup uses. A quiet look for their updates feeds the sidebar's count;
    // it is skipped when a look from the last few hours is still good.
    /** Each system of the setup with the emulator chosen for it, as ES-DE is asked about it. */
    fun esdePicks(): List<EsdePick> = catalog.systems.filter { it.id in chosen }.map { recipe ->
        val emulator = chosenEmulator(recipe)
        EsdePick(
            recipe = recipe,
            emulator = emulator,
            folderName = volume?.card?.folderFor(recipe.id)?.name,
            installedPackage = Prefs.loadPackageId(context, emulator.name),
        )
    }

    val setupEmulators = catalog.systems.filter { it.id in chosen }.map { chosenEmulator(it) } +
        catalog.apps.filter { it.id in extras }.map { it.app }
    val setupNames = setupEmulators.map { it.name }
    LaunchedEffect(setupNames, resumeCount) {
        if (setupEmulators.isNotEmpty()) {
            updateTally = withContext(Dispatchers.IO) {
                UpdateWatch.watch(context, setupEmulators)
                try {
                    UpdateWatch.refresh(context, setupEmulators)
                } catch (_: Exception) {
                    UpdateWatch.tally(context)
                }
            }
        }
    }
    // A tap on the update notification lands on the Updates screen.
    LaunchedEffect(openRequest) {
        if (openRequest?.first == UpdateWatch.OPEN_UPDATES) open(Section.UPDATES)
    }

    Shell(
        device = device.displayName,
        current = sectionOf(screen),
        onOpen = { open(it) },
        counts = mapOf(Section.UPDATES to (updateTally?.count ?: 0)),
        link = linkState,
        // The pairing guide opened from the walkthrough is part of it, so its steps stay in the sidebar.
        walk = if (screen == Screen.Walk || (screen == Screen.Link && linkReturn == Screen.Walk)) {
            WalkRail(
                current = walkStep,
                reached = walkReached,
                onOpen = {
                    if (walkWorking == null && (it != walkStep || screen == Screen.Link)) {
                        if (it != walkStep) walkGo(it)
                        screen = Screen.Walk
                    }
                },
                onLeave = { if (walkWorking == null) leaveWalk() },
            )
        } else {
            null
        },
    ) {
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
                onContinue = { screen = Screen.Systems },
                guided = if (Walks.decode(Prefs.loadOption(context, WALK_PLACE)) != null) "Resume setup" else "Guided setup",
                // A device nobody has set up yet is led to the walkthrough first.
                guidedFirst = Prefs.loadSelection(context) == null || Walks.decode(Prefs.loadOption(context, WALK_PLACE)) != null,
                onGuided = { startWalk() },
            )

            Screen.Systems -> SystemsScreen(
                catalog = catalog,
                scan = volume?.card,
                selected = chosen,
                photos = photos,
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
                    onBack = { screen = Screen.Systems },
                )
            }

            Screen.Apps -> {
                // Every app is listed whether or not it is in the setup, so each is looked for.
                LaunchedEffect(resumeCount) { catalog.apps.forEach { InstallManager.refresh(context, it.app) } }
                AppsScreen(
                    apps = catalog.apps,
                    extras = extras,
                    installStates = InstallManager.states,
                    onOpen = { screen = Screen.Extra(it) },
                    onBack = { screen = Screen.Detect },
                )
            }

            is Screen.Extra -> {
                val extra = catalog.appById(current.appId)
                if (extra == null) {
                    screen = Screen.Apps
                } else {
                    LaunchedEffect(extra.id, resumeCount) { InstallManager.refresh(context, extra.app) }
                    ExtraScreen(
                        extra = extra,
                        on = extra.id in extras,
                        installState = InstallManager.states[extra.app.name] ?: InstallState.Idle,
                        notice = InstallManager.notices[extra.app.name],
                        onInstall = { InstallManager.install(context, extra.app) },
                        onAllowInstalls = {
                            try {
                                context.startActivity(InstallManager.permissionIntent(context))
                            } catch (_: ActivityNotFoundException) {
                                // No such settings page on this device. Android will ask during the install instead.
                            }
                        },
                        onCancelInstall = { InstallManager.cancel(context, extra.app) },
                        onOpenPage = { url ->
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (_: ActivityNotFoundException) {
                                // No browser on this device.
                            }
                        },
                        onToggle = { toggleExtra(extra.id) },
                        onBack = { screen = Screen.Apps },
                    )
                }
            }

            Screen.Esde -> {
                val picks = esdePicks()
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
                    onBack = { screen = Screen.Review },
                )
            }

            Screen.Tools -> {
                val steps = listOf<Triple<String, String, () -> Unit>>(
                    Triple("Hotkeys", "choose a button for each action") { openRetroArch(Screen.Hotkeys) },
                    Triple("Menu look", "its style, colours and icons") { openRetroArch(Screen.Look) },
                    Triple("Shaders", "a TV or handheld-screen look, for every core or just one") { openRetroArch(Screen.Shaders) },
                    Triple("Overlays", "a bezel around the game, such as a Game Boy or an old TV") { openRetroArch(Screen.Overlays) },
                    Triple("Cores", "download and install the cores your systems use, through wireless debugging") {
                        if (!coresWorking) {
                            coresWorking = true
                            toolsMessage = "Working out which cores your systems use…"
                            val picks = esdePicks()
                            scope.launch {
                                toolsMessage = withContext(Dispatchers.IO) {
                                    try {
                                        CoreInstall.run(context, catalog, picks) { line -> scope.launch { toolsMessage = line } }
                                    } catch (error: Throwable) {
                                        "That didn't work: ${error.message ?: error.javaClass.simpleName}."
                                    }
                                }
                                coresWorking = false
                            }
                        }
                    },
                )
                ToolsScreen(
                    title = "RetroArch",
                    intro = "Each of these reads RetroArch's own settings, shows what it would change, and writes only that.",
                    tools = steps,
                    message = toolsMessage,
                    onBack = { screen = Screen.Review },
                )
            }

            Screen.Shaders -> {
                LaunchedEffect(raReload, resumeCount) {
                    val (view, setup) = withContext(Dispatchers.IO) {
                        val view = RetroArchHookup.load(context, catalog)
                        view to (view as? RetroArchView.Ready)?.let { RetroArchHookup.shaderSetup(context, it) }
                    }
                    raView = view
                    shaderSetup = setup
                }
                val ready = raView as? RetroArchView.Ready
                val setup = shaderSetup
                // Reading the presets looks at a few small files, so it is only done when something changed.
                val rows = remember(raView, setup, raPicks) {
                    if (ready != null && setup != null) {
                        // All cores first, then the scaling that suits every shader, then each core.
                        val presets = ShaderPresets.rows(setup.configDir, setup.catalog, raPicks)
                        presets.take(1) + ShaderPresets.scalingRow(ready.values, raPicks) + presets.drop(1)
                    } else {
                        emptyList()
                    }
                }
                val changes = remember(raView, setup, raPicks) {
                    if (ready != null && setup != null) ShaderPresets.changes(setup.configDir, setup.catalog, raPicks) else emptyMap()
                }
                val scaling = if (ready != null) ShaderPresets.scalingChange(ready.values, raPicks) else emptyMap()
                PickerScreen(
                    title = "RetroArch shaders",
                    intro = "RetroArch needs its shaders downloaded first: Main Menu, Online Updater, Update Slang Shaders. " +
                        "Close RetroArch before applying. Press A on a row to choose.",
                    view = raView,
                    rows = rows,
                    changes = changes.size + scaling.size,
                    message = raMessage,
                    extra = null,
                    onPick = { key, value ->
                        raPicks = raPicks + (key to value)
                        raMessage = null
                    },
                    onApply = {
                        if (ready != null && setup != null) {
                            scope.launch {
                                raMessage = withContext(Dispatchers.IO) {
                                    // RetroArch only loads a preset by itself with both of these switched on.
                                    val switches = if (changes.values.any { it != ShaderPresets.NONE }) {
                                        mapOf("video_shader_enable" to "true", "auto_shaders_enable" to "true")
                                    } else {
                                        emptyMap()
                                    }
                                    val wanted = switches + scaling
                                    val switchedOn = wanted.isEmpty() || RetroArchHookup.apply(ready, wanted)
                                    if (!switchedOn) {
                                        "Nothing was written: RetroArch's settings changed while this screen was open. Close RetroArch and try again."
                                    } else {
                                        val failed = ShaderPresets.apply(setup.configDir, setup.shaderDir, setup.catalog, changes)
                                        if (failed.isEmpty()) {
                                            "Done. ${changes.size + scaling.size} written. A file that was there before is kept beside it as .loadout-backup."
                                        } else {
                                            "${changes.size - failed.size} written, ${failed.size} could not be. RetroArch's settings folder may be closed to Loadout."
                                        }
                                    }
                                }
                                raPicks = emptyMap()
                                raReload += 1
                            }
                        }
                    },
                    onSetUpLink = { openLinkGuide(current) },
                    onBack = { leaveRetroArch() },
                    side = { row ->
                        val option = setup?.catalog?.byId(row.value)
                        if (row.key == ShaderPresets.SCALING) {
                            ShaderSide(
                                picture = null,
                                look = null,
                                title = "${row.title}: ${row.titleOf(row.value)}",
                                note = "On: every game pixel is the same size, so shader grids and scanlines come out even, with a thin black border. " +
                                    "Off: the picture fills the screen's height, and the lines are slightly uneven.",
                            )
                        } else ShaderSide(
                            picture = when (row.value) {
                                ShaderPresets.NONE -> shaderPicture("none")
                                ShaderPresets.OWN -> null
                                else -> option?.let { shaderPicture(it.id) }
                            },
                            look = option?.look ?: "plain",
                            title = row.titleOf(row.value),
                            note = when (row.value) {
                                ShaderPresets.NONE -> "No shader: the picture as the core draws it."
                                ShaderPresets.OWN -> "A preset you made yourself. Loadout leaves it alone."
                                else -> option?.note.orEmpty()
                            },
                        )
                    },
                )
            }

            Screen.Overlays -> {
                LaunchedEffect(raReload, resumeCount) {
                    val (view, setup) = withContext(Dispatchers.IO) {
                        val view = RetroArchHookup.load(context, catalog)
                        view to (view as? RetroArchView.Ready)?.let { RetroArchHookup.overlaySetup(context, it) }
                    }
                    raView = view
                    overlaySetup = setup
                }
                val ready = raView as? RetroArchView.Ready
                val setup = overlaySetup
                // Reading each core's settings looks at a few small files, so it is only done when something changed.
                val rows = remember(raView, setup, raPicks) {
                    if (ready != null && setup != null) {
                        OverlayPresets.rows(ready.values, setup.configDir, setup.catalog, setup.labels, raPicks)
                    } else {
                        emptyList()
                    }
                }
                val changes = remember(raView, setup, raPicks) {
                    if (ready != null && setup != null) OverlayPresets.changes(ready.values, setup.configDir, setup.catalog, raPicks) else emptyMap()
                }
                PickerScreen(
                    title = "RetroArch overlays",
                    intro = "RetroArch needs its overlays downloaded first: Main Menu, Online Updater, Update Overlays. " +
                        "Close RetroArch before applying. Press A on a row to choose.",
                    view = raView,
                    rows = rows,
                    changes = changes.size,
                    message = raMessage,
                    extra = null,
                    onPick = { key, value ->
                        raPicks = raPicks + (key to value)
                        raMessage = null
                    },
                    onApply = {
                        if (ready != null && setup != null) {
                            scope.launch {
                                raMessage = withContext(Dispatchers.IO) {
                                    val wanted = LinkedHashMap<String, String>()
                                    changes[OverlayPresets.ALL]?.let { wanted += OverlayPresets.forAll(it, setup.catalog, setup.overlayDir) }
                                    // RetroArch only reads a core's own settings with this switched on.
                                    if (changes.any { it.key != OverlayPresets.ALL && it.value != OverlayPresets.SAME }) wanted[OverlayPresets.OVERRIDES] = "true"
                                    if (!RetroArchHookup.apply(ready, wanted)) {
                                        "Nothing was written: RetroArch's settings changed while this screen was open. Close RetroArch and try again."
                                    } else {
                                        val failed = OverlayPresets.apply(setup.configDir, setup.overlayDir, setup.catalog, changes)
                                        if (failed.isEmpty()) {
                                            "Done. ${changes.size} written. A file that was there before is kept beside it as .loadout-backup."
                                        } else {
                                            "${changes.size - failed.size} written, ${failed.size} could not be. RetroArch's settings folder may be closed to Loadout."
                                        }
                                    }
                                }
                                raPicks = emptyMap()
                                raReload += 1
                            }
                        }
                    },
                    onSetUpLink = { openLinkGuide(current) },
                    onBack = { leaveRetroArch() },
                    side = { row ->
                        val option = setup?.catalog?.byId(row.value)
                        MenuSide(
                            picture = option?.let { overlayPicture(it.id) },
                            title = row.titleOf(row.value),
                            note = when (row.value) {
                                OverlayPresets.OFF -> "No overlay: plain black beside the game."
                                OverlayPresets.SAME -> "Nothing of its own: this core shows whatever All cores has."
                                OverlayPresets.OWN -> "RetroArch's touch controls, or an overlay set up another way. Loadout leaves it alone."
                                else -> option?.note.orEmpty()
                            },
                            caption = "The real overlay over Loadout's test picture, as on a 1080p screen.",
                            missing = "",
                        )
                    },
                    sideWidth = 250.dp,
                )
            }

            Screen.Hotkeys, Screen.Look -> {
                LaunchedEffect(raReload, resumeCount, current) {
                    raView = withContext(Dispatchers.IO) { RetroArchHookup.load(context, catalog) }
                }
                val ready = raView as? RetroArchView.Ready
                val hotkeys = current == Screen.Hotkeys
                val values = ready?.values.orEmpty()
                val rows = when {
                    ready == null -> emptyList()
                    hotkeys -> RetroArchHotkeys.rows(values, raPicks)
                    else -> RetroArchLook.rows(values, raPicks)
                }
                val changes = when {
                    ready == null -> emptyMap()
                    hotkeys -> RetroArchHotkeys.changes(values, raPicks)
                    else -> RetroArchLook.changes(values, raPicks)
                }
                val menuSide: @Composable (PickRow) -> Unit = { row ->
                    val picture = RetroArchLook.picture(row, rows)
                    MenuSide(
                        picture = picture?.let { menuPicture(it) },
                        title = "${row.title}: ${row.titleOf(row.value)}",
                        // Each icon set was captured once, so it is not in the menu's own colour.
                        note = if (row.key == "xmb_theme" && picture != null) "Icon sets are pictured on XMB's blue, whatever colour yours is." else "",
                    )
                }
                PickerScreen(
                    title = if (hotkeys) "RetroArch hotkeys" else "RetroArch menu look",
                    intro = if (hotkeys) {
                        "Close RetroArch first, or it will undo these when it exits. Press A on an action to choose its button."
                    } else {
                        "Close RetroArch first, or it will undo these when it exits. Press A on a row to choose."
                    },
                    view = raView,
                    rows = rows,
                    changes = changes.size,
                    message = raMessage,
                    extra = if (hotkeys && ready != null) {
                        "Loadout's set" to {
                            raPicks = raPicks + RetroArchHotkeys.defaults
                            raMessage = "Hold Select, then: Start quits, R1 saves, L1 loads, R2 fast forwards, Y opens the menu, X shows the frame rate. Apply to write it."
                        }
                    } else {
                        null
                    },
                    onPick = { key, value ->
                        raPicks = raPicks + (key to value)
                        raMessage = null
                    },
                    onApply = {
                        if (ready != null) {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { RetroArchHookup.apply(ready, changes) }
                                raMessage = if (ok) {
                                    "Done. ${changes.size} ${if (changes.size == 1) "setting" else "settings"} written. RetroArch's original file is kept beside it as .loadout-backup."
                                } else {
                                    "Nothing was written: RetroArch's settings changed while this screen was open. Close RetroArch and try again."
                                }
                                if (ok) raPicks = emptyMap()
                                raReload += 1
                            }
                        }
                    },
                    onSetUpLink = { openLinkGuide(current) },
                    onBack = { leaveRetroArch() },
                    side = if (hotkeys) null else menuSide,
                    sideWidth = 250.dp,
                )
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
                    onBack = { screen = Screen.Review },
                )
            }

            Screen.Updates -> {
                val emulators = setupEmulators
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
                    val view = withContext(Dispatchers.IO) { Updates.load(context, emulators) }
                    updatesView = view
                    // The screen has just looked, so the sidebar's count and any notice follow it.
                    if (view is UpdatesView.Ready && view.rows.any { it.status != UpdateStatus.FAILED }) {
                        updateTally = withContext(Dispatchers.IO) { UpdateWatch.record(context, view.rows) }
                    }
                    UpdateWatch.clearNotice(context)
                }
                UpdatesScreen(
                    view = updatesView,
                    installStates = InstallManager.states,
                    notices = InstallManager.notices,
                    notifying = updateNotify,
                    onNotify = {
                        when {
                            updateNotify -> {
                                UpdateWatch.setNotifying(context, false)
                                updateNotify = false
                            }
                            NotificationManagerCompat.from(context).areNotificationsEnabled() -> {
                                UpdateWatch.setNotifying(context, true)
                                updateNotify = true
                            }
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                                updateNoticePrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else -> openNotificationSettings()
                        }
                    },
                    onMarkCurrent = { rows ->
                        Updates.markCurrent(context, rows)
                        updatesReload += 1
                    },
                    onUpdate = { rows -> InstallManager.installAll(context, rows.map { it.emulator }) },
                    onAllowInstalls = {
                        try {
                            context.startActivity(InstallManager.permissionIntent(context))
                        } catch (_: ActivityNotFoundException) {
                            openSettingsPage(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        }
                    },
                    onBack = { screen = Screen.Review },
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
                    onSetUpLink = { openLinkGuide(Screen.Settings) },
                    onBack = { leaveSettings() },
                )
            }

            Screen.Backup -> {
                LaunchedEffect(toolsReload, volume) {
                    savedSetups = withContext(Dispatchers.IO) { SetupFiles.perDevice(SetupFiles.find(Storage.volumeRoots(context))) }
                }
                val mine = savedSetups.firstOrNull { it.second.profile == device.profileId }?.second
                // A setup is the list of systems and emulator choices, saved for another device to take up.
                val saveRows = listOf<Triple<String, String, () -> Unit>>(
                    Triple(
                        "Save this setup",
                        if (mine != null) "saved ${mine.savedOn} · A to save again" else "write it to the card for another device",
                    ) {
                        val root = volume?.root ?: Environment.getExternalStorageDirectory()
                        val setup = currentSetup()
                        scope.launch {
                            backupMessage = withContext(Dispatchers.IO) {
                                try {
                                    "Saved to ${SetupFiles.write(root, setup).path}. Games, saves and settings files are not in it."
                                } catch (_: Exception) {
                                    "Loadout couldn't write to ${root.path}. The card may be read-only."
                                }
                            }
                            toolsReload += 1
                        }
                    },
                )
                LaunchedEffect(backupReload, cardReload) {
                    cardCopies = withContext(Dispatchers.IO) {
                        BackupHookup.cardFolders(context, catalog)?.let { CardShare.plan(it) }
                    }
                }
                // Both apps read the same card files, so each can be given the other's to load from its second slot.
                val shareRows = cardCopies?.let { copies ->
                    val fresh = copies.filter { it.status == CardStatus.COPY }
                    val stale = copies.filter { it.status == CardStatus.DIFFERS }
                    val apps = CardShare.family.joinToString(" and ")
                    val detail = when {
                        copies.isEmpty() -> "Neither $apps has a memory card yet"
                        fresh.isNotEmpty() -> "$apps · ${plural(fresh.size, "card", "cards")} to copy across, ${sizeText(fresh.sumOf { it.size })} · A to copy"
                        stale.isNotEmpty() ->
                            "${plural(stale.size, "copy is", "copies are")} out of date · A to bring ${if (stale.size == 1) "it" else "them"} up to date, each kept beside itself first"
                        else -> "$apps each have the other's cards. Pick one for slot 2 in the app's memory card settings"
                    }
                    listOf(
                        Triple<String, String, () -> Unit>("Share PS2 memory cards", detail) {
                            val todo = fresh.ifEmpty { stale }
                            if (todo.isNotEmpty()) {
                                val bytes = todo.sumOf { it.size }
                                if (bytes + 50_000_000L > Environment.getExternalStorageDirectory().usableSpace) {
                                    backupMessage = "There isn't room on this handheld for the copies. They need ${sizeText(bytes)}."
                                } else {
                                    manageBackup("Copying memory cards…") {
                                        val failed = withContext(Dispatchers.IO) { CardShare.apply(todo, replace = fresh.isEmpty()) }
                                        cardReload += 1
                                        val done = todo.size - failed.size
                                        val how = "In each app's memory card settings, put the card named \"(from …)\" in slot 2. Your own cards were not changed."
                                        if (failed.isEmpty()) {
                                            "${plural(done, "card", "cards")} copied. $how"
                                        } else {
                                            "$done copied, ${failed.size} could not be: ${Backups.names(failed)}. Close both emulators and try again."
                                        }
                                    }
                                }
                            }
                        },
                    )
                }.orEmpty()
                val useRows = savedSetups.filter { it.second.profile != device.profileId }.map { (_, setup) ->
                    Triple<String, String, () -> Unit>(
                        "Use the ${setup.device} setup",
                        "${setup.systems.size} systems · saved ${setup.savedOn}",
                    ) {
                        val count = useSetup(setup)
                        backupMessage = "Now using the ${setup.device} setup: $count systems. Go back to Your setup to install what's missing."
                    }
                }
                LaunchedEffect(backupReload, resumeCount) {
                    // Coming back from another app must not restart the list while a copy is running.
                    if (backupWorking == null) backupView = withContext(Dispatchers.IO) { BackupHookup.load(context, catalog) }
                }
                val ready = backupView as? BackupView.Ready
                val place = ready?.places?.getOrNull(backupPlace)
                BackupScreen(
                    view = backupView,
                    place = backupPlace,
                    off = backupOff,
                    offParts = backupOffParts,
                    working = backupWorking,
                    message = backupMessage,
                    onPlace = { backupPlace = it },
                    onToggle = { kind -> backupOff = if (kind.id in backupOff) backupOff - kind.id else backupOff + kind.id },
                    onTogglePart = { kind, part ->
                        val key = BackupPlanner.partKey(kind, part)
                        backupOffParts = if (key in backupOffParts) backupOffParts - key else backupOffParts + key
                    },
                    onBackUp = {
                        if (ready != null && place != null) {
                            val items = BackupHookup.items(ready, place, backupOff, backupOffParts)
                            if (items.isEmpty()) return@BackupScreen
                            val bytes = items.sumOf { it.size }
                            if (bytes + 50_000_000L > place.free) {
                                backupMessage = "There isn't room on ${if (place.removable) "the card" else "this handheld"} for this backup. Leave something out, or free some space."
                            } else {
                                backupMessage = null
                                backupWorking = "Copying ${items.size} files…"
                                // The setup is saved beside the backup, so a new device can take up both together.
                                val setup = currentSetup()
                                scope.launch {
                                    val reasons = LinkedHashMap<String, String>()
                                    val (dir, failed) = withContext(Dispatchers.IO) {
                                        val dir = Backups.freshDir(place.root, device.profileId, java.time.LocalDate.now().toString())
                                        runCatching { SetupFiles.write(place.root, setup) }
                                        dir to BackupPlanner.run(
                                            items,
                                            dir,
                                            device.displayName,
                                            device.profileId,
                                            java.time.LocalDate.now().toString(),
                                            progress = { done ->
                                                if (done % 10 == 0) scope.launch { backupWorking = "Copying $done of ${items.size} files…" }
                                            },
                                            reasons = reasons,
                                        )
                                    }
                                    val done = items.size - failed.size
                                    // Which files were left out, and what Android said about them.
                                    val why = reasons.values.distinct().joinToString("; ")
                                    backupMessage = when {
                                        done == 0 -> "Nothing could be copied to ${dir.path}. Android said: ${why.ifEmpty { "nothing more" }}."
                                        failed.isEmpty() -> "Done. $done ${if (done == 1) "file" else "files"} copied to ${dir.path}. The originals are where they were."
                                        else -> "$done copied, ${failed.size} left out: ${Backups.names(failed)}. Android said: $why. The rest is in ${dir.path}."
                                    }
                                    backupWorking = null
                                    backupReload += 1
                                }
                            }
                        }
                    },
                    onRestore = { backup ->
                        restoreView = RestoreView.Loading
                        restoreMessage = null
                        restoreReplace = false
                        screen = Screen.Restore(backup)
                    },
                    onSetUpLink = { openLinkGuide(Screen.Backup) },
                    saveRows = saveRows + shareRows,
                    useRows = useRows,
                    onBack = { leaveSettings() },
                    actions = backupActions,
                )
            }

            is Screen.Restore -> {
                LaunchedEffect(restoreReload, resumeCount, current.backup) {
                    if (backupWorking == null) {
                        restoreView = withContext(Dispatchers.IO) { BackupHookup.loadRestore(context, catalog, current.backup) }
                    }
                }
                RestoreScreen(
                    view = restoreView,
                    replace = restoreReplace,
                    working = backupWorking,
                    message = restoreMessage,
                    onReplace = { restoreReplace = !restoreReplace },
                    onApply = { rows ->
                        val replace = restoreReplace
                        val total = RestorePlanner.count(rows, replace)
                        backupWorking = "Copying $total files…"
                        scope.launch {
                            val failed = withContext(Dispatchers.IO) {
                                RestorePlanner.apply(rows, replace) { done ->
                                    if (done % 10 == 0) scope.launch { backupWorking = "Copying $done of $total files…" }
                                }
                            }
                            val done = total - failed.size
                            restoreMessage = if (failed.isEmpty()) {
                                "Done. $done ${if (done == 1) "file" else "files"} restored. Open Emulator settings next to fit them to this screen."
                            } else {
                                "$done restored, ${failed.size} could not be written: ${Backups.names(failed)}. Close the emulators and try again."
                            }
                            backupWorking = null
                            restoreReload += 1
                        }
                    },
                    onSetUpLink = { openLinkGuide(current) },
                    onBack = { openBackup() },
                )
            }

            Screen.Walk -> when (walkStep) {
                WalkStep.PERMISSIONS -> {
                    val installsOk = remember(resumeCount, walkReload) { InstallManager.canInstallApps(context) }
                    val noticesOk = remember(resumeCount, linkReload) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
                    // Once connected, Loadout allows itself file access and installs, saving two trips to Android's settings.
                    LaunchedEffect(linkState) {
                        if (linkState == LinkState.CONNECTED && (!Storage.hasAccess() || !InstallManager.canInstallApps(context))) {
                            walkWorking = "Connected. Allowing file access and installs…"
                            withContext(Dispatchers.IO) { DebugLink.allowOwn(context) }
                            hasAccess = Storage.hasAccess()
                            if (hasAccess) rescanCount += 1
                            walkMessage = if (hasAccess) null else "Loadout couldn't allow file access by itself here. Press Allow file access to do it in Android's settings."
                            walkWorking = null
                            walkReload += 1
                        }
                    }
                    WalkPermissionsScreen(
                        link = linkState,
                        byHand = walkByHand,
                        files = hasAccess,
                        installs = installsOk,
                        notifications = noticesOk,
                        working = walkWorking,
                        message = walkMessage,
                        // The guide connects by itself on a device that is already paired.
                        onLink = {
                            walkByHand = false
                            Prefs.saveOption(context, WALK_BY_HAND, "")
                            openLinkGuide(Screen.Walk)
                        },
                        onByHand = {
                            walkByHand = true
                            Prefs.saveOption(context, WALK_BY_HAND, "1")
                        },
                        onFiles = {
                            try {
                                context.startActivity(Storage.accessIntent(context))
                            } catch (_: ActivityNotFoundException) {
                                context.startActivity(Storage.fallbackAccessIntent())
                            }
                        },
                        onInstalls = {
                            try {
                                context.startActivity(InstallManager.permissionIntent(context))
                            } catch (_: ActivityNotFoundException) {
                                openSettingsPage(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                            }
                        },
                        onNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openNotificationSettings()
                            }
                        },
                        onNext = { walkGo(WalkStep.SETUP) },
                    )
                }

                WalkStep.SETUP -> {
                    val picked = chosen.size
                    LaunchedEffect(volume, resumeCount, walkReload) {
                        // A zip file whose backup is already unpacked here is not offered again.
                        walkZips = withContext(Dispatchers.IO) {
                            val have = Backups.find(Storage.volumeRoots(context)).map { it.dir.name.substringBefore(" (") }
                            BackupHookup.zips(context).filter { it.folder !in have }
                        }
                        val found = withContext(Dispatchers.IO) {
                            val roots = Storage.volumeRoots(context)
                            val backups = Backups.find(roots)
                            SetupFiles.perDevice(SetupFiles.find(roots)).map { (_, setup) ->
                                val backup = Walks.backupFor(setup, backups)
                                val detail = listOf(
                                    plural(setup.systems.size, "system", "systems"),
                                    "saved ${setup.savedOn}",
                                    if (backup != null) "with its backup from ${backup.manifest.savedOn}" else "no backup of it found",
                                ).joinToString(" · ")
                                WalkOption("Like your ${setup.device}", detail, setup, backup)
                            }
                        }
                        walkOptions = found + WalkOption(
                            "What's picked in Loadout now",
                            "${plural(picked, "system", "systems")} · nothing is restored",
                            null,
                            null,
                        )
                    }
                    val index = walkPicked.coerceIn(0, maxOf(0, walkOptions.size - 1))
                    val option = walkOptions.getOrNull(index)
                    val appsOn = walkApps ?: Walks.apps(option?.setup, extras, catalog.apps.map { it.id })
                    WalkSetupScreen(
                        options = walkOptions,
                        picked = index,
                        kinds = option?.backup?.let { Walks.kinds(it) }.orEmpty(),
                        offKinds = walkOffKinds,
                        onPick = {
                            // Another setup brings its own apps, so the ticks start again from it.
                            if (it != index) walkApps = null
                            walkPicked = it
                        },
                        apps = catalog.apps.map { it.id to it.app.name },
                        appsOn = appsOn,
                        onToggleApp = { walkApps = if (it in appsOn) appsOn - it else appsOn + it },
                        zips = walkZips.map { "${it.manifest.device} · ${it.manifest.savedOn}" to "${sizeText(it.bytes)} in ${it.file.name} · A to unpack it" },
                        message = walkWorking ?: walkMessage,
                        onUnpack = { index ->
                            val zip = walkZips.getOrNull(index)
                            if (zip != null && walkWorking == null) {
                                scope.launch {
                                    // Beside the file itself when there is room, otherwise wherever there is.
                                    val places = withContext(Dispatchers.IO) { BackupHookup.backupPlaces(context) }
                                    val place = places.sortedByDescending { zip.file.path.startsWith(it.root.path + "/") }
                                        .firstOrNull { zip.bytes + 50_000_000L <= it.free }
                                    if (place == null) {
                                        walkMessage = "There isn't room to unpack it. It needs ${sizeText(zip.bytes)}."
                                    } else {
                                        walkWorking = "Unpacking to ${placeText(place)}…"
                                        walkMessage = try {
                                            val result = withContext(Dispatchers.IO) { BackupArchive.unpack(zip, place.root) }
                                            if (result.failed.isEmpty()) "Unpacked. Its setup is in the list now." else "Unpacked, but ${result.failed.size} left out: ${Backups.names(result.failed)}."
                                        } catch (error: Exception) {
                                            "That didn't work: ${Backups.why(error)}."
                                        }
                                        walkWorking = null
                                        walkReload += 1
                                    }
                                }
                            }
                        },
                        onToggleKind = { walkOffKinds = if (it in walkOffKinds) walkOffKinds - it else walkOffKinds + it },
                        onNext = {
                            option?.setup?.let { useSetup(it) }
                            // The apps ticked here are the setup's apps from now on.
                            extras = appsOn
                            Prefs.saveOption(context, EXTRAS, extras.joinToString("\n"))
                            walkApps = null
                            walkBackup = option?.backup
                            // Another device's files are meant to win here; this device's own are kept unless asked.
                            walkReplace = option?.backup?.manifest?.profile?.let { it != device.profileId } ?: false
                            walkRestore = RestoreView.Loading
                            walkInstallStarted = false
                            // A setup chosen afresh starts its count of installs again.
                            walkFresh = emptySet()
                            Prefs.saveOption(context, WALK_FRESH, "")
                            walkGo(WalkStep.INSTALL)
                        },
                    )
                }

                WalkStep.INSTALL -> {
                    val emulators = setupEmulators.distinctBy { AppMatcher.baseName(it.name) }
                    // A paired device installs through wireless debugging, which needs no permission of Loadout's own.
                    val canInstall = remember(resumeCount, linkState) { InstallManager.canInstallApps(context) || DebugLink.wasPaired(context) }
                    LaunchedEffect(setupNames, canInstall) {
                        if (canInstall && !walkInstallStarted && emulators.isNotEmpty()) {
                            walkInstallStarted = true
                            // A device paired for wireless debugging installs through it, with no prompt for each app.
                            InstallManager.quiet = DebugLink.wasPaired(context)
                            val absent = withContext(Dispatchers.IO) { emulators.filter { InstallManager.findInstalled(context, it) == null } }
                            emulators.filter { it !in absent }.forEach { InstallManager.refresh(context, it) }
                            if (absent.isNotEmpty()) {
                                walkFresh = walkFresh + absent.map { AppMatcher.baseName(it.name) }
                                Prefs.saveOption(context, WALK_FRESH, walkFresh.joinToString("\n"))
                            }
                            // One after another, so Android shows a single prompt at a time.
                            InstallManager.installAll(context, absent)
                        } else if (!canInstall) {
                            emulators.forEach { InstallManager.refresh(context, it) }
                        }
                    }
                    LaunchedEffect(resumeCount) {
                        // Coming back from Android's prompt: anything not in the middle of an install is looked at again.
                        if (walkInstallStarted) emulators.forEach { InstallManager.refresh(context, it) }
                    }
                    val rows = emulators.map { emulator ->
                        val name = AppMatcher.baseName(emulator.name)
                        when (val state = InstallManager.states[emulator.name]) {
                            is InstallState.Installed -> WalkInstallRow(name, "installed", WalkMark.DONE)
                            is InstallState.Downloading -> WalkInstallRow(name, "downloading ${state.percent}%", WalkMark.ACTIVE)
                            InstallState.WaitingForApproval -> WalkInstallRow(name, "waiting for your OK", WalkMark.ACTIVE)
                            InstallState.Installing -> WalkInstallRow(name, "installing", WalkMark.ACTIVE)
                            InstallState.Checking -> WalkInstallRow(name, "queued", WalkMark.IDLE)
                            InstallState.NeedsPermission -> WalkInstallRow(name, "needs Android's permission", WalkMark.IDLE)
                            is InstallState.Failed -> WalkInstallRow(name, "failed: ${state.message}", WalkMark.IDLE)
                            else -> WalkInstallRow(
                                name,
                                if (emulator.source?.downloadable == true) "not installed" else "no installer, get it yourself",
                                WalkMark.IDLE,
                            )
                        }
                    }
                    val waiting = emulators.filter { InstallManager.states[it.name] !is InstallState.Installed && it.source?.downloadable == true }
                    WalkInstallScreen(
                        // Paired is enough to say so: the connection is opened when the first download is ready.
                        quiet = linkState != LinkState.NONE,
                        rows = rows,
                        busy = emulators.any {
                            val state = InstallManager.states[it.name]
                            state?.busy == true || state == InstallState.WaitingForApproval
                        },
                        needsPermission = !canInstall && waiting.isNotEmpty(),
                        canRetry = waiting.isNotEmpty(),
                        onAllow = {
                            try {
                                context.startActivity(InstallManager.permissionIntent(context))
                            } catch (_: ActivityNotFoundException) {
                                openSettingsPage(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                            }
                        },
                        onRetry = { InstallManager.installAll(context, waiting) },
                        onNext = { walkGo(WalkStep.RESTORE) },
                    )
                }

                WalkStep.RESTORE -> {
                    val backup = walkBackup
                    LaunchedEffect(walkReload, resumeCount, backup) {
                        if (backup != null && walkWorking == null) {
                            walkRestore = withContext(Dispatchers.IO) { BackupHookup.loadRestore(context, catalog, backup) }
                        }
                    }
                    val ready = walkRestore as? RestoreView.Ready
                    val rows = Walks.wanted(ready?.rows.orEmpty(), walkOffKinds)
                    val toApply = rows.filter { it.status == RestoreStatus.READY }
                    val count = RestorePlanner.count(toApply, walkReplace)
                    WalkRestoreScreen(
                        hasBackup = backup != null,
                        from = backup?.let { "the ${it.manifest.device} backup of ${it.manifest.savedOn}" }.orEmpty(),
                        loading = backup != null && ready == null,
                        rows = rows,
                        toOpen = Walks.toOpen(rows),
                        count = count,
                        differing = toApply.sumOf { it.differing.size },
                        replace = walkReplace,
                        working = walkWorking,
                        message = walkMessage,
                        onOpen = { name ->
                            scope.launch {
                                val intent = withContext(Dispatchers.IO) {
                                    val all = catalog.systems.flatMap { listOf(it.emulator) + it.alternates }
                                    all.filter { AppMatcher.baseName(it.name) == name }
                                        .firstNotNullOfOrNull { InstallManager.findInstalled(context, it) }
                                        ?.let { context.packageManager.getLaunchIntentForPackage(it.packageId) }
                                }
                                try {
                                    if (intent != null) context.startActivity(intent)
                                    walkMessage = if (intent != null) null else "Loadout couldn't open $name. Open it yourself, close it, then come back."
                                } catch (_: ActivityNotFoundException) {
                                    walkMessage = "Loadout couldn't open $name. Open it yourself, close it, then come back."
                                }
                            }
                        },
                        onReplace = { walkReplace = !walkReplace },
                        onRestore = {
                            val replace = walkReplace
                            walkWorking = "Copying $count files…"
                            walkMessage = null
                            scope.launch {
                                val failed = withContext(Dispatchers.IO) {
                                    RestorePlanner.apply(toApply, replace) { done ->
                                        if (done % 10 == 0) scope.launch { walkWorking = "Copying $done of $count files…" }
                                    }
                                }
                                val done = count - failed.size
                                walkMessage = if (failed.isEmpty()) {
                                    "Done. ${plural(done, "file", "files")} restored."
                                } else {
                                    "$done restored, ${failed.size} could not be written: ${Backups.names(failed)}. Close the emulators and try again."
                                }
                                walkWorking = null
                                walkReload += 1
                            }
                        },
                        onNext = { walkGo(WalkStep.APPLY) },
                    )
                }

                WalkStep.APPLY -> {
                    val picks = catalog.systems.filter { it.id in chosen }.map { it to chosenEmulator(it) }
                    LaunchedEffect(walkReload, resumeCount) {
                        if (walkWorking == null) {
                            walkPlan = withContext(Dispatchers.IO) { WalkHookup.load(context, catalog, device, picks, volume) }
                        }
                    }
                    val plan = walkPlan
                    WalkApplyScreen(
                        plan = plan,
                        off = walkOff,
                        count = plan?.count(walkOff) ?: 0,
                        working = walkWorking,
                        message = walkMessage,
                        onToggle = { walkOff = if (it in walkOff) walkOff - it else walkOff + it },
                        onApply = {
                            if (plan != null) {
                                val off = walkOff
                                walkWorking = "Applying…"
                                walkMessage = null
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) { WalkHookup.apply(context, plan, off) }
                                    walkMessage = if (result.failed == 0) {
                                        "Done. ${plural(result.written, "change", "changes")} written."
                                    } else {
                                        "${result.written} written, ${result.failed} could not be. The rows below show what is still open."
                                    }
                                    walkWorking = null
                                    walkReload += 1
                                }
                            }
                        },
                        onNext = { walkGo(WalkStep.FINISH) },
                    )
                }

                WalkStep.FINISH -> {
                    val picks = catalog.systems.filter { it.id in chosen }.map { it to chosenEmulator(it) }
                    LaunchedEffect(Unit) {
                        walkOutcome = withContext(Dispatchers.IO) {
                            val emulators = setupEmulators.distinctBy { AppMatcher.baseName(it.name) }
                            val (have, lack) = emulators.partition { InstallManager.findInstalled(context, it) != null }
                            val restore = walkBackup?.let { (BackupHookup.loadRestore(context, catalog, it) as? RestoreView.Ready)?.rows }
                                ?.let { Walks.wanted(it, walkOffKinds) }
                            val plan = WalkHookup.load(context, catalog, device, picks, volume)
                            DebugLink.finish(context)
                            WalkHookup.outcome(
                                installed = have.map { AppMatcher.baseName(it.name) },
                                missing = lack.map { AppMatcher.baseName(it.name) },
                                restore = restore,
                                plan = plan,
                                fresh = walkFresh,
                                // The cores this setup plays with, by the names RetroArch lists them under.
                                cores = setupEmulators.mapNotNull { Regex("^RetroArch \\((.+)\\)$").find(it.name)?.groupValues?.get(1) }.distinct(),
                            )
                        }
                    }
                    // Where the time went, from the moment each step was opened to the moment it was left.
                    val times = listOf(WalkStep.INSTALL, WalkStep.RESTORE, WalkStep.APPLY)
                        .joinToString(" · ") { "${it.title} ${Walks.timeText(walkSpent[it] ?: 0L)}" } +
                        " · Whole walkthrough ${Walks.timeText(walkSpent.values.sum())}"
                    val esde = remember { EsdeHookup.launchIntent(context) }
                    WalkDoneScreen(
                        device = device.displayName,
                        outcome = walkOutcome,
                        times = times,
                        hasEsde = esde != null,
                        onOpenEsde = {
                            try {
                                if (esde != null) context.startActivity(esde)
                            } catch (_: ActivityNotFoundException) {
                                // ES-DE was removed since the screen opened.
                            }
                        },
                        onLeave = { leaveWalk() },
                    )
                }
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
                                LinkResult.NotFound -> LinkSteps.notFound(
                                    wireless = DebugLink.wirelessDebuggingOn(context),
                                    restarted = DebugLink.canToggleWireless(context),
                                )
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
                    forSetup = linkReturn == Screen.Walk,
                )
            }
        }
    }
}
