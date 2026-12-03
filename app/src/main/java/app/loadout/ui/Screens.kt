package app.loadout.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.loadout.data.Catalog
import app.loadout.data.Emulator
import app.loadout.data.ExtraApp
import app.loadout.data.SystemRecipe
import app.loadout.debug.LinkChecks
import app.loadout.debug.LinkStep
import app.loadout.debug.LinkSteps
import app.loadout.debug.PairState
import app.loadout.device.DeviceInfo
import app.loadout.install.AppMatcher
import app.loadout.install.BiosView
import app.loadout.install.DriverFit
import app.loadout.install.DriverRow
import app.loadout.install.DriversView
import app.loadout.install.EsdeView
import app.loadout.install.InstallState
import app.loadout.install.SettingsView
import app.loadout.install.UpdateRow
import app.loadout.install.UpdateStatus
import app.loadout.install.UpdatesView
import app.loadout.storage.BiosRow
import app.loadout.storage.BiosStatus
import app.loadout.storage.CardScan
import app.loadout.storage.EsdeRow
import app.loadout.storage.EsdeStatus
import app.loadout.storage.FolderPlanner
import app.loadout.storage.KeptData
import app.loadout.storage.SettingChange
import app.loadout.storage.SettingsRow
import app.loadout.storage.SettingsStatus
import app.loadout.storage.StandaloneState
import app.loadout.storage.Storage
import app.loadout.storage.VolumeScan

internal val ScreenPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp)

@Composable
internal fun TopBar(left: String, right: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(left, size = 22.sp, weight = FontWeight.Bold)
        Label(right, size = 13.sp, color = Palette.Muted)
    }
}

@Composable
internal fun BottomBar(content: @Composable RowScope.() -> Unit) {
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.Border),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content()
        }
    }
}

internal fun requestFocusSafely(requester: FocusRequester) {
    try {
        requester.requestFocus()
    } catch (_: IllegalStateException) {
        // The target is not on screen yet. Focus simply stays where it is.
    }
}

// ---------------------------------------------------------------- Detect

@Composable
fun DetectScreen(
    device: DeviceInfo,
    volume: VolumeScan?,
    hasAccess: Boolean,
    scanning: Boolean,
    onGrantAccess: () -> Unit,
    onRescan: () -> Unit,
    onContinue: () -> Unit,
    guided: String? = null,
    guidedFirst: Boolean = false,
    onGuided: () -> Unit = {},
) {
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(hasAccess) { requestFocusSafely(primaryFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TopBar("Device", "")
        Label(
            text = if (hasAccess) {
                "Loadout read the device and the card. Check the details, then pick your systems."
            } else {
                "Loadout needs permission to read the card. It only looks. Nothing is moved or deleted."
            },
            size = 13.sp,
            color = Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            InfoRow("Device", device.displayName)
            InfoRow("Screens", if (device.dualScreen) "Dual screen" else "Single screen")
            InfoRow("Chipset", device.chipset)
            InfoRow("Storage", storageSummary(volume, hasAccess, scanning))
            InfoRow("Games found", gamesSummary(volume, hasAccess, scanning), divider = false)
        }
        BottomBar {
            KeyHint("A", "Select")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (hasAccess) {
                ActionButton(text = "Rescan card", onClick = onRescan)
                // The walkthrough leads on a device that is not set up yet; otherwise it sits beside Continue.
                val lead = guided != null && guidedFirst
                if (guided != null) {
                    ActionButton(
                        text = guided,
                        onClick = onGuided,
                        primary = lead,
                        modifier = if (lead) Modifier.focusRequester(primaryFocus) else Modifier,
                    )
                }
                ActionButton(
                    text = "Continue",
                    onClick = onContinue,
                    primary = !lead,
                    modifier = if (lead) Modifier else Modifier.focusRequester(primaryFocus),
                )
            } else {
                ActionButton(text = "Skip scan", onClick = onContinue)
                if (guided != null) ActionButton(text = guided, onClick = onGuided)
                ActionButton(
                    text = "Allow file access",
                    onClick = onGrantAccess,
                    primary = true,
                    modifier = Modifier.focusRequester(primaryFocus),
                )
            }
        }
    }
}

private fun storageSummary(volume: VolumeScan?, hasAccess: Boolean, scanning: Boolean): String = when {
    !hasAccess -> "Needs file access"
    scanning && volume == null -> "Scanning…"
    volume == null -> "Not scanned"
    else -> {
        val layout = if (volume.card.romsRoot != null) "ES-DE layout found" else "no ROMs folder yet"
        "${volume.label} · ${Storage.formatSize(volume.sizeBytes)} · $layout"
    }
}

private fun gamesSummary(volume: VolumeScan?, hasAccess: Boolean, scanning: Boolean): String = when {
    !hasAccess -> "Unknown"
    scanning && volume == null -> "Scanning…"
    volume == null -> "Unknown"
    else -> "${volume.card.totalGames} games in ${volume.card.systemsWithGames} systems"
}

// ---------------------------------------------------------------- Systems

@Composable
fun SystemsScreen(
    catalog: Catalog,
    scan: CardScan?,
    selected: Set<String>,
    photos: Map<String, ImageBitmap>,
    onToggle: (String) -> Unit,
    onDetails: (String) -> Unit,
    onContinue: () -> Unit,
) {
    // Systems in the setup come first, then the rest, each group in alphabetical order.
    // The order is fixed when the screen opens so tiles do not jump while you toggle them.
    val ordered = remember(catalog) {
        catalog.systems.sortedWith(
            compareByDescending<SystemRecipe> { it.id in selected }.thenBy { it.name.lowercase() },
        )
    }
    val firstTile = remember { FocusRequester() }
    LaunchedEffect(Unit) { requestFocusSafely(firstTile) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Label("Pick your systems", size = 24.sp, weight = FontWeight.Bold)
                Label(
                    "Systems with games on your card start selected.",
                    size = 13.sp,
                    color = Palette.Muted,
                )
                Label("Console pictures are public domain, from Wikimedia Commons.", size = 11.sp, color = Palette.Muted, maxLines = 1)
            }
            Label("${selected.size} selected", size = 14.sp, weight = FontWeight.SemiBold)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(ordered, key = { _, item -> item.id }) { index, recipe ->
                SystemTile(
                    recipe = recipe,
                    photo = photos[recipe.id],
                    games = scan?.gamesFor(recipe.id) ?: 0,
                    on = recipe.id in selected,
                    onToggle = { onToggle(recipe.id) },
                    onDetails = { onDetails(recipe.id) },
                    modifier = if (index == 0) Modifier.focusRequester(firstTile) else Modifier,
                )
            }
        }
        BottomBar {
            KeyHint("A", "Toggle")
            KeyHint("X", "Details")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            ActionButton(text = "Continue", onClick = onContinue, primary = true)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SystemTile(
    recipe: SystemRecipe,
    photo: ImageBitmap?,
    games: Int,
    on: Boolean,
    onToggle: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val borderColor = when {
        focused -> Palette.Text
        on -> Palette.Accent
        else -> Palette.Border
    }
    val note = when {
        games > 0 -> if (games == 1) "1 game" else "$games games"
        on -> "Folder will be created"
        else -> "Not selected"
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(106.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.key == Key.ButtonX && event.type == KeyEventType.KeyUp) {
                    onDetails()
                    true
                } else {
                    false
                }
            }
            .clip(shape)
            .background(if (on) Palette.SurfaceOn else Palette.Surface)
            .border(if (focused) 3.dp else 2.dp, borderColor, shape)
            .combinedClickable(onClick = onToggle, onLongClick = onDetails)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Most consoles are black, so each picture sits on a white panel to stay readable.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(if (photo != null) Color.White else Palette.IconBg),
            contentAlignment = Alignment.Center,
        ) {
            if (photo != null) {
                Image(
                    bitmap = photo,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                SystemIcon(recipe.kind, size = 22.dp)
            }
            if (on) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Palette.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    CheckMark(color = Palette.OnAccent, size = 13.dp)
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 2.dp)) {
            Label(recipe.name, size = 11.sp, weight = FontWeight.SemiBold, maxLines = 1)
            Label(note, size = 10.sp, color = Palette.Muted, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- Detail

@Composable
fun DetailScreen(
    recipe: SystemRecipe,
    scan: CardScan?,
    device: DeviceInfo,
    on: Boolean,
    chosen: Emulator,
    onChoose: (Emulator) -> Unit,
    installState: InstallState,
    notice: String?,
    onInstall: () -> Unit,
    onAllowInstalls: () -> Unit,
    onCancelInstall: () -> Unit,
    onOpenPage: (String) -> Unit,
    onToggle: () -> Unit,
    removal: Removal,
    onUninstall: () -> Unit,
    onConfirmUninstall: () -> Unit,
    onCancelUninstall: () -> Unit,
    onBack: () -> Unit,
) {
    val games = scan?.gamesFor(recipe.id) ?: 0
    val folder = scan?.folderFor(recipe.id)
    val primaryFocus = remember { FocusRequester() }
    val asking = removal is Removal.Confirm || removal is Removal.Working
    LaunchedEffect(asking) { requestFocusSafely(primaryFocus) }
    // An emulator that another source keeps updated gets no install button: Loadout leaves it alone.
    val managedElsewhere = installState is InstallState.Installed && installState.managedBy != null
    val source = chosen.source
    val showInstallButton = source?.downloadable == true && !managedElsewhere
    // The download page is offered when Loadout cannot download the emulator, or just failed to.
    val showPageButton = source != null && source.url.isNotBlank() && installState !is InstallState.Installed &&
        (!source.downloadable || installState is InstallState.Failed)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopBar("Systems / ${recipe.name}", "Loadout")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(200.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Surface)
                    .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Label(recipe.code, size = 36.sp, weight = FontWeight.Bold)
                Label(
                    "${recipe.name} · ${if (games == 1) "1 game" else "$games games"}",
                    size = 13.sp,
                    color = Palette.Muted,
                )
                StatusLine(on, if (on) "In your setup" else "Not in your setup")
                StatusLine(
                    folder != null,
                    if (folder != null) "Folder found: ${folder.name}" else "Folder: ${recipe.folders.first()} (not on card)",
                )
                StatusLine(
                    installState is InstallState.Installed,
                    if (installState is InstallState.Installed) {
                        "${AppMatcher.baseName(chosen.name)} installed"
                    } else {
                        "${AppMatcher.baseName(chosen.name)} not found"
                    },
                )
                if (recipe.dualScreen) {
                    StatusLine(
                        device.dualScreen,
                        if (device.dualScreen) "Uses both screens here" else "Single-screen layout here",
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Label("EMULATOR", size = 11.sp, color = Palette.Muted, weight = FontWeight.SemiBold)
                for (option in listOf(recipe.emulator) + recipe.alternates) {
                    val inUse = option.name == chosen.name
                    val kind = if (option.name == recipe.emulator.name) "Recommended" else "Alternate"
                    EmulatorRow(
                        name = option.name,
                        tag = if (inUse) "$kind · In use" else kind,
                        highlighted = inUse,
                        onClick = { onChoose(option) },
                    )
                }
                if (recipe.alternates.isNotEmpty()) {
                    Label("Move up and press A on an emulator to use it for this system.", size = 12.sp, color = Palette.Muted)
                }
                Label(
                    installStatusText(chosen, installState),
                    size = 13.sp,
                    color = if (installState is InstallState.Failed) Palette.Warn else Palette.Text,
                )
                if (notice != null) {
                    Label("Update check failed: $notice", size = 13.sp, color = Palette.Warn)
                }
                Label(supportNote(recipe.support), size = 13.sp, color = Palette.Muted)
                Spacer(Modifier.height(2.dp))
                if (removal is Removal.Problem) {
                    Label("Nothing was uninstalled. ${removal.message}", size = 13.sp, color = Palette.Warn)
                }
                if (removal is Removal.Confirm || removal is Removal.Working) {
                    val name = AppMatcher.baseName(chosen.name)
                    val data = (removal as? Removal.Confirm)?.data
                    val stays = "Your games and everything on the card stay where they are."
                    Label(
                        when {
                            removal is Removal.Working -> "Copying $name's folder…"
                            data == null ->
                                "Loadout can't read $name's own folder on this device, so saves or settings kept only inside the app would be lost when Android uninstalls it. $stays"
                            data.files == 0 -> "$name's own folder is empty, so there is nothing to keep. $stays"
                            else ->
                                "Android deletes $name's own folder when the app is uninstalled. Loadout will first copy it " +
                                    "(${plural(data.files, "file", "files")}, ${sizeText(data.bytes)}) to Loadout/Kept on internal storage. $stays"
                        },
                        size = 13.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (removal is Removal.Confirm) {
                            ActionButton(
                                text = when {
                                    data == null -> "Uninstall anyway"
                                    data.files == 0 -> "Uninstall $name"
                                    else -> "Copy data and uninstall"
                                },
                                onClick = onConfirmUninstall,
                                textColor = Palette.Warn,
                            )
                            ActionButton(text = "Cancel", onClick = onCancelUninstall, modifier = Modifier.focusRequester(primaryFocus))
                        }
                    }
                } else
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (showInstallButton) {
                        ActionButton(
                            text = when (installState) {
                                InstallState.NeedsPermission -> "Allow installs"
                                InstallState.Checking, is InstallState.Downloading, InstallState.Installing -> "Working…"
                                InstallState.WaitingForApproval -> "Try again"
                                is InstallState.Installed -> "Check for update"
                                else -> "Install ${chosen.name}"
                            },
                            onClick = when {
                                installState == InstallState.NeedsPermission -> onAllowInstalls
                                installState.busy -> ({})
                                else -> onInstall
                            },
                            primary = installState !is InstallState.Installed && !installState.busy,
                            modifier = Modifier.focusRequester(primaryFocus),
                        )
                    }
                    if (installState == InstallState.WaitingForApproval) {
                        ActionButton(text = "Cancel install", onClick = onCancelInstall)
                    }
                    if (showPageButton) {
                        ActionButton(
                            text = "Open download page",
                            onClick = { onOpenPage(source?.url.orEmpty()) },
                            primary = !showInstallButton,
                            modifier = if (showInstallButton) Modifier else Modifier.focusRequester(primaryFocus),
                        )
                    }
                    ActionButton(
                        text = "Back",
                        onClick = onBack,
                        modifier = if (showInstallButton || showPageButton) Modifier else Modifier.focusRequester(primaryFocus),
                    )
                    ActionButton(
                        text = if (on) "Remove from setup" else "Add to setup",
                        onClick = onToggle,
                        textColor = if (on) Palette.Warn else Palette.Text,
                    )
                    if (removal is Removal.Offer || removal is Removal.Problem) {
                        ActionButton(
                            text = "Uninstall ${AppMatcher.baseName(chosen.name)}",
                            onClick = onUninstall,
                            textColor = Palette.Warn,
                        )
                    }
                }
            }
        }
        BottomBar {
            KeyHint("A", "Select")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            Label("Removing a system keeps your games and saves.", size = 13.sp, color = Palette.Muted)
        }
    }
}

/** The apps that are not a system's emulator: PC game launchers and tools, under the heading each belongs to. */
@Composable
fun AppsScreen(
    apps: List<ExtraApp>,
    extras: Set<String>,
    installStates: Map<String, InstallState>,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { requestFocusSafely(firstFocus) }
    val inSetup = apps.count { it.id in extras }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Apps", "$inSetup of ${apps.size} in your setup")
        Label(
            "PC game apps and tools. Open one to install it. Add it to your setup and guided setup installs it on the next handheld too.",
            size = 13.sp,
            color = Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            var first = true
            for ((group, members) in apps.groupBy { it.group }) {
                Label(
                    group.uppercase(),
                    size = 11.sp,
                    color = Palette.Muted,
                    weight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 2.dp),
                )
                for (extra in members) {
                    val state = installStates[extra.app.name] ?: InstallState.Idle
                    val on = extra.id in extras
                    val status = when {
                        state is InstallState.Installed -> "Installed"
                        state is InstallState.Failed -> "Install failed"
                        state.busy -> "Working…"
                        else -> "Not installed"
                    }
                    SetupRow(
                        name = extra.app.name,
                        value = "$status${if (on) " · in your setup" else ""} · ${extra.about}",
                        onClick = { onOpen(extra.id) },
                        modifier = if (first) Modifier.focusRequester(firstFocus) else Modifier,
                        mark = if (state is InstallState.Installed) RowMark.DONE else RowMark.NONE,
                    )
                    first = false
                }
            }
        }
        BottomBar {
            KeyHint("A", "Open")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            ActionButton(text = "Back", onClick = onBack)
        }
    }
}

/** The page of an app that is not a system's emulator: what it is, what it needs, and its install. */
@Composable
fun ExtraScreen(
    extra: ExtraApp,
    on: Boolean,
    installState: InstallState,
    notice: String?,
    onInstall: () -> Unit,
    onAllowInstalls: () -> Unit,
    onCancelInstall: () -> Unit,
    onOpenPage: (String) -> Unit,
    onToggle: () -> Unit,
    onBack: () -> Unit,
) {
    val app = extra.app
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(extra.id) { requestFocusSafely(primaryFocus) }
    // An app that another source keeps updated gets no install button: Loadout leaves it alone.
    val managedElsewhere = installState is InstallState.Installed && installState.managedBy != null
    val source = app.source
    val showInstallButton = source?.downloadable == true && !managedElsewhere
    val showPageButton = source != null && source.url.isNotBlank() && installState !is InstallState.Installed &&
        (!source.downloadable || installState is InstallState.Failed)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopBar("Apps / ${app.name}", "Loadout")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(200.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Surface)
                    .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Label(app.name, size = 24.sp, weight = FontWeight.Bold)
                Label(extra.group, size = 13.sp, color = Palette.Muted)
                StatusLine(on, if (on) "In your setup" else "Not in your setup")
                StatusLine(
                    installState is InstallState.Installed,
                    if (installState is InstallState.Installed) "Installed" else "Not found on this device",
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Label(extra.about, size = 14.sp)
                if (extra.needs.isNotBlank()) {
                    Label(extra.needs, size = 13.sp, color = Palette.Muted)
                }
                Label(
                    installStatusText(app, installState),
                    size = 13.sp,
                    color = if (installState is InstallState.Failed) Palette.Warn else Palette.Text,
                )
                if (notice != null) {
                    Label("Update check failed: $notice", size = 13.sp, color = Palette.Warn)
                }
                Label(
                    if (on) {
                        "It is in your setup, so guided setup installs it and Updates watches it. Removing it from your setup doesn't uninstall it."
                    } else {
                        "Add it to your setup and guided setup installs it on the next handheld too."
                    },
                    size = 13.sp,
                    color = Palette.Muted,
                )
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (showInstallButton) {
                        ActionButton(
                            text = when (installState) {
                                InstallState.NeedsPermission -> "Allow installs"
                                InstallState.Checking, is InstallState.Downloading, InstallState.Installing -> "Working…"
                                InstallState.WaitingForApproval -> "Try again"
                                is InstallState.Installed -> "Check for update"
                                else -> "Install ${app.name}"
                            },
                            onClick = when {
                                installState == InstallState.NeedsPermission -> onAllowInstalls
                                installState.busy -> ({})
                                else -> onInstall
                            },
                            primary = installState !is InstallState.Installed && !installState.busy,
                            modifier = Modifier.focusRequester(primaryFocus),
                        )
                    }
                    if (installState == InstallState.WaitingForApproval) {
                        ActionButton(text = "Cancel install", onClick = onCancelInstall)
                    }
                    if (showPageButton) {
                        ActionButton(
                            text = "Open download page",
                            onClick = { onOpenPage(source?.url.orEmpty()) },
                            primary = !showInstallButton,
                            modifier = if (showInstallButton) Modifier else Modifier.focusRequester(primaryFocus),
                        )
                    }
                    ActionButton(
                        text = if (on) "Remove from setup" else "Add to setup",
                        onClick = onToggle,
                        textColor = if (on) Palette.Warn else Palette.Text,
                        modifier = if (showInstallButton || showPageButton) Modifier else Modifier.focusRequester(primaryFocus),
                    )
                }
            }
        }
        BottomBar {
            KeyHint("A", "Select")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            // Back sits here, away from the other buttons, so their row fits whatever they say.
            ActionButton(text = "Back", onClick = onBack)
        }
    }
}

private fun installStatusText(emulator: Emulator, state: InstallState): String = when (state) {
    InstallState.Idle ->
        if (emulator.source == null) {
            "Loadout can't install ${emulator.name} yet. Its download source hasn't been set up."
        } else if (!emulator.source.downloadable) {
            "Not found on this device. Loadout can't download ${AppMatcher.baseName(emulator.name)} itself yet. Open its official download page, install it, then come back."
        } else {
            "Press Install to check. If ${emulator.name} is already on this device and current, nothing is changed."
        }
    InstallState.NeedsPermission ->
        "Android needs your OK before Loadout can install apps. Press Allow installs, switch it on, come back, then press Install."
    InstallState.Checking -> "Checking the latest release…"
    is InstallState.Downloading -> "Downloading… ${state.percent}%"
    InstallState.Installing -> "Installing through wireless debugging…"
    InstallState.WaitingForApproval ->
        "Waiting for you to approve the install. If no prompt is showing, press Try again."
    is InstallState.Installed -> when (state.managedBy) {
        null -> "Installed · version ${state.version}"
        "the Play Store" -> "Installed · version ${state.version} · the Play Store keeps it updated, so Loadout leaves it alone."
        "its own updater" -> "Installed · version ${state.version} · it updates itself from inside the app, so Loadout leaves updates to it."
        else -> "Installed · version ${state.version} · it came from another source, so Loadout leaves it alone."
    }
    is InstallState.Failed -> state.message
}

private fun supportNote(support: String): String = when (support) {
    "experimental" -> "Experimental on Android. Few games run well."
    "install-first" -> "Tuned settings for this system come later."
    else -> "Fully supported system."
}

@Composable
private fun StatusLine(ok: Boolean, text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ok) {
            CheckMark(size = 15.dp)
        } else {
            Box(
                Modifier
                    .size(15.dp)
                    .padding(3.dp)
                    .border(2.dp, Palette.Muted, RoundedCornerShape(50)),
            )
        }
        Label(text, size = 13.sp, color = if (ok) Palette.Text else Palette.Muted)
    }
}

@Composable
private fun EmulatorRow(name: String, tag: String, highlighted: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val borderColor = when {
        focused -> Palette.Text
        highlighted -> Palette.Accent
        else -> Palette.Border
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (highlighted) Palette.SurfaceOn else Palette.Surface)
            .border(if (focused) 3.dp else if (highlighted) 2.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(name, size = 15.sp, weight = FontWeight.SemiBold, maxLines = 1)
        Label(tag, size = 12.sp, color = if (highlighted) Palette.Accent else Palette.Muted)
    }
}

// ---------------------------------------------------------------- Review

@Composable
fun ReviewScreen(
    catalog: Catalog,
    volume: VolumeScan?,
    selected: Set<String>,
    installStates: Map<String, InstallState>,
    emulatorFor: (SystemRecipe) -> Emulator,
    onOpen: (String) -> Unit,
    onFoldersCreated: () -> Unit,
    onBack: () -> Unit,
) {
    val scan = volume?.card
    val chosen = catalog.systems.filter { it.id in selected }
    val missing = remember(volume, selected) {
        if (volume != null) FolderPlanner.plan(volume.root, volume.card, catalog, selected) else emptyList()
    }
    var confirming by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(confirming) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar(if (confirming) "Create folders" else "Your setup", "${chosen.size} systems")
        Label(
            text = when {
                confirming -> "Loadout will create these empty folders. Nothing that exists is changed."
                notice != null -> notice.orEmpty()
                else -> "Open a system to install its emulator. Systems without an installer yet are marked."
            },
            size = 13.sp,
            color = Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (confirming) {
                for (folder in missing) {
                    Label(
                        folder.absolutePath,
                        size = 13.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            } else {
                if (chosen.isEmpty()) {
                    Label(
                        "No systems selected. Go back and pick some.",
                        size = 14.sp,
                        color = Palette.Muted,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                chosen.forEachIndexed { index, recipe ->
                    val emulator = emulatorFor(recipe)
                    val source = emulator.source
                    val state = installStates[emulator.name] ?: InstallState.Idle
                    val emulatorText = when {
                        state is InstallState.Installed -> "installed"
                        state is InstallState.Failed -> "install failed"
                        state.busy -> "working…"
                        source == null -> "no installer yet"
                        !source.downloadable -> "not found"
                        else -> "not found"
                    }
                    val folderText = if (scan?.folderFor(recipe.id) != null) "folder found" else "folder missing"
                    SetupRow(
                        name = "${recipe.code} · ${recipe.name}",
                        value = "${AppMatcher.baseName(emulator.name)} · $emulatorText · $folderText",
                        onClick = { onOpen(recipe.id) },
                        modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        mark = if (state is InstallState.Installed && scan?.folderFor(recipe.id) != null) RowMark.DONE else RowMark.NONE,
                    )
                }
            }
        }
        BottomBar {
            KeyHint("A", if (confirming) "Select" else "Open")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (confirming) {
                ActionButton(text = "Cancel", onClick = { confirming = false })
                ActionButton(
                    text = "Create ${missing.size} folders",
                    primary = true,
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = {
                        val failed = FolderPlanner.create(missing)
                        notice = if (failed.isEmpty()) {
                            "Created ${missing.size} folders."
                        } else {
                            "Could not create ${failed.size} of ${missing.size} folders. The card may be read-only."
                        }
                        confirming = false
                        onFoldersCreated()
                    },
                )
            } else {
                if (missing.isNotEmpty()) {
                    ActionButton(text = "Create ${missing.size} missing folders", onClick = { confirming = true })
                }
                ActionButton(text = "Back", onClick = onBack)
            }
        }
    }
}

/**
 * What sits at the front of a row: a tick box the user switches (ON, OFF), a plain tick for
 * something already as it should be (DONE), or an empty space that keeps the rows lined up (NONE).
 */
enum class RowMark { NONE, ON, OFF, DONE }

/** A row with a title and its detail underneath. A screen that uses marks gives every row one. */
@Composable
internal fun SetupRow(
    name: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mark: RowMark? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .border(2.dp, if (focused) Palette.Text else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mark != null) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                when (mark) {
                    RowMark.ON -> TickBox(true)
                    RowMark.OFF -> TickBox(false)
                    RowMark.DONE -> CheckMark(color = Palette.Accent, size = 16.dp)
                    RowMark.NONE -> {}
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(name, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1)
            if (value.isNotEmpty()) Label(value, size = 12.sp, color = Palette.Muted, maxLines = 2)
        }
    }
}

// ---------------------------------------------------------------- ES-DE

@Composable
fun EsdeScreen(
    view: EsdeView,
    message: String?,
    onApply: (List<EsdeRow>) -> Unit,
    onUseTheme: (String) -> Unit,
    onBack: () -> Unit,
) {
    val rows = (view as? EsdeView.Ready)?.rows.orEmpty()
    // Changes that would replace a choice made inside ES-DE start switched off.
    var included by remember(rows) {
        mutableStateOf(rows.filter { it.status == EsdeStatus.CHANGE && !it.replacesUserChoice }.map { it.systemId }.toSet())
    }
    val toApply = rows.filter { it.systemId in included }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Set up ES-DE", if (view is EsdeView.Ready) "${toApply.size} to change" else "")
        Label(
            text = message ?: when (view) {
                EsdeView.Loading -> "Reading ES-DE's setup…"
                EsdeView.NotInstalled -> "ES-DE isn't installed on this device. Install it, open it once, then come back."
                EsdeView.NoDataFolder ->
                    "ES-DE hasn't been set up yet. Open ES-DE once, choose its data folder, close it, then come back."
                EsdeView.NoSystemList -> "Loadout couldn't read ES-DE's list of emulators, so it won't change anything."
                is EsdeView.Ready ->
                    "Close ES-DE first, or it may undo these changes. Each file is backed up before it is edited. Press A on a row to include or skip it."
            },
            size = 13.sp,
            color = if (message != null) Palette.Text else Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            rows.forEachIndexed { index, row ->
                val current = row.current.ifBlank { "its default" }
                val text = when (row.status) {
                    EsdeStatus.ALREADY -> "${row.emulator} · already set"
                    EsdeStatus.NOT_LISTED -> "ES-DE doesn't list ${row.emulator} · stays on $current"
                    EsdeStatus.NO_SYSTEM -> "ES-DE has no entry for this system"
                    EsdeStatus.CHANGE ->
                        if (row.systemId in included) "$current → ${row.emulator} · will change"
                        else "stays on $current · A to switch to ${row.emulator}"
                    EsdeStatus.ADDABLE ->
                        if (row.systemId in included) "add ${row.emulator} to ES-DE and switch · will change"
                        else "ES-DE doesn't list ${row.emulator} · A to add it and switch"
                }
                SetupRow(
                    name = row.title,
                    value = text,
                    onClick = {
                        if (row.status == EsdeStatus.CHANGE || row.status == EsdeStatus.ADDABLE) {
                            included = if (row.systemId in included) included - row.systemId else included + row.systemId
                        }
                    },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    mark = when (row.status) {
                        EsdeStatus.ALREADY -> RowMark.DONE
                        EsdeStatus.CHANGE, EsdeStatus.ADDABLE -> if (row.systemId in included) RowMark.ON else RowMark.OFF
                        else -> RowMark.NONE
                    },
                )
            }
        }
        BottomBar {
            KeyHint("A", "Toggle")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            val offer = (view as? EsdeView.Ready)?.themeOffer
            if (offer != null) {
                ActionButton(text = "Use downloaded theme", onClick = { onUseTheme(offer) })
            }
            if (toApply.isNotEmpty()) {
                ActionButton(
                    text = if (toApply.size == 1) "Apply 1 change" else "Apply ${toApply.size} changes",
                    onClick = { onApply(toApply) },
                    primary = true,
                )
            }
            ActionButton(
                text = "Back",
                onClick = onBack,
                modifier = if (rows.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

// ---------------------------------------------------------------- Emulator settings

private fun shorten(value: String): String = if (value.length > 38) value.take(37) + "…" else value

private fun changeText(change: SettingChange): String {
    val old = change.old
    return if (old == null) {
        "${change.key}: ${shorten(change.new)} (added)"
    } else {
        "${change.key}: ${shorten(old.ifEmpty { "empty" })} → ${shorten(change.new)}"
    }
}

internal fun plural(count: Int, one: String, many: String): String = if (count == 1) "1 $one" else "$count $many"

internal fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format("%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    else -> "${maxOf(1, bytes / 1000)} KB"
}

/** Where an uninstall stands on the system's page. */
sealed interface Removal {
    data object None : Removal

    /** The emulator is installed, no longer in the setup, and no other system uses it. */
    data object Offer : Removal

    /** data: what a copy of the emulator's own folder would hold, or null when it cannot be read. */
    data class Confirm(val packageId: String, val folder: String, val data: KeptData?) : Removal
    data object Working : Removal
    data class Problem(val message: String) : Removal
}

@Composable
fun SettingsScreen(
    view: SettingsView,
    message: String?,
    onApply: (List<SettingsRow>) -> Unit,
    onSetUpLink: () -> Unit,
    onBack: () -> Unit,
) {
    val ready = view as? SettingsView.Ready
    val rows = ready?.rows.orEmpty()
    var skipped by remember(rows) { mutableStateOf(emptySet<String>()) }
    val toApply = rows.filter { it.status == SettingsStatus.READY && it.emulator !in skipped }
    val changeCount = toApply.sumOf { it.changes.size }
    // Offer the wireless debugging guide when something sits in a folder Android keeps closed.
    val needsLink = ready != null && !ready.linked && rows.any { it.status == SettingsStatus.LOCKED || it.lockedFiles > 0 }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Emulator settings", if (ready != null) "$changeCount to change" else "")
        Label(
            text = message ?: when (view) {
                SettingsView.Loading -> "Comparing your emulators' settings…"
                SettingsView.NoTemplates -> "Loadout couldn't read its settings templates, so it won't change anything."
                is SettingsView.Ready ->
                    (if (view.tunedOn != null) "These settings were tuned on the ${view.tunedOn}; controls may differ here. " else "") +
                        (if (view.linked) "Wireless debugging is connected. " else "") +
                        "Close the emulators first, or they may undo these changes. Each file is backed up before it is edited. Press A on a row to include or skip it."
            },
            size = 13.sp,
            color = if (message != null) Palette.Text else Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            rows.forEachIndexed { index, row ->
                val included = row.emulator !in skipped
                val locked = if (row.lockedFiles > 0) " · ${plural(row.lockedFiles, "file needs", "files need")} wireless debugging" else ""
                val unread = (if (row.unreadable > 0) " · ${plural(row.unreadable, "file", "files")} left alone, unreadable" else "") +
                    (if (row.notCreated > 0) " · ${plural(row.notCreated, "file", "files")} not created by the emulator yet" else "")
                val text = when (row.status) {
                    SettingsStatus.NOT_INSTALLED -> "not installed"
                    SettingsStatus.NO_FOLDER -> "open it once so it creates its settings, then come back$unread"
                    SettingsStatus.LOCKED -> "Android keeps this folder closed · needs wireless debugging"
                    SettingsStatus.MATCHES -> "already matches$locked$unread"
                    SettingsStatus.READY ->
                        if (included) "${plural(row.changes.size, "setting", "settings")} will change$locked$unread"
                        else "skipped · A to include"
                }
                SetupRow(
                    name = row.emulator,
                    value = text,
                    onClick = {
                        if (row.status == SettingsStatus.READY) {
                            skipped = if (included) skipped + row.emulator else skipped - row.emulator
                        }
                    },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    mark = when (row.status) {
                        SettingsStatus.READY -> if (included) RowMark.ON else RowMark.OFF
                        SettingsStatus.MATCHES -> RowMark.DONE
                        else -> RowMark.NONE
                    },
                )
                if (row.status == SettingsStatus.READY && included) {
                    val shown = row.changes.take(6)
                    for (change in shown) {
                        Label(
                            changeText(change),
                            size = 12.sp,
                            color = Palette.Muted,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 42.dp, end = 10.dp, bottom = 4.dp),
                        )
                    }
                    if (row.changes.size > shown.size) {
                        Label(
                            "and ${row.changes.size - shown.size} more",
                            size = 12.sp,
                            color = Palette.Muted,
                            modifier = Modifier.padding(start = 42.dp, bottom = 6.dp),
                        )
                    }
                }
            }
        }
        BottomBar {
            KeyHint("A", "Toggle")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (needsLink) {
                ActionButton(text = "Wireless debugging", onClick = onSetUpLink, primary = toApply.isEmpty())
            }
            if (toApply.isNotEmpty()) {
                ActionButton(
                    text = "Apply ${plural(changeCount, "change", "changes")}",
                    onClick = { onApply(toApply) },
                    primary = true,
                )
            }
            ActionButton(
                text = "Back",
                onClick = onBack,
                modifier = if (rows.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

// ---------------------------------------------------------------- Setup tools

/** A short menu: a title, a line of introduction, and rows that each open something or do something. */
@Composable
fun ToolsScreen(title: String, intro: String, tools: List<Triple<String, String, () -> Unit>>, message: String?, onBack: () -> Unit) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { requestFocusSafely(firstFocus) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar(title, "")
        Label(
            message ?: intro,
            size = 13.sp,
            color = if (message != null) Palette.Text else Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            tools.forEachIndexed { index, (name, value, open) ->
                SetupRow(
                    name = name,
                    value = value,
                    onClick = open,
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
        BottomBar {
            KeyHint("A", "Select")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            ActionButton(text = "Back", onClick = onBack)
        }
    }
}

// ---------------------------------------------------------------- Updates

private fun updateText(row: UpdateRow, state: InstallState?, notice: String?): String {
    val version = "version ${row.version}"
    return when {
        // A check that ended without an answer says why, so the row never just resets.
        notice != null && state?.busy != true -> "$version · couldn't update: $notice"
        state is InstallState.Installed && state.managedBy == "another source" ->
            "$version · a different edition is installed, so Loadout left it alone"
        state == InstallState.Checking -> "checking…"
        state == InstallState.Installing -> "installing…"
        state is InstallState.Downloading -> "downloading ${state.percent}%"
        state == InstallState.WaitingForApproval -> "waiting for your OK in Android's prompt"
        state == InstallState.NeedsPermission -> "waiting for Android's permission to install apps"
        state is InstallState.Failed -> "failed: ${state.message}"
        else -> when (row.status) {
            UpdateStatus.CURRENT -> "$version · up to date"
            UpdateStatus.AVAILABLE -> "$version · update available"
            // The newest release's name is shown beside what is installed, so the two can be compared by eye.
            UpdateStatus.UNCHECKED -> if (row.latestName != null) "$version · newest release is ${row.latestName} · A to check" else "$version · not checked yet · A to check"
            UpdateStatus.ELSEWHERE -> "$version · updated by ${row.managedBy}"
            UpdateStatus.NO_SOURCE -> "$version · no installer yet"
            UpdateStatus.FAILED -> "$version · couldn't check: ${row.detail ?: "no answer"}"
        }
    }
}

@Composable
fun UpdatesScreen(
    view: UpdatesView,
    installStates: Map<String, InstallState>,
    notices: Map<String, String>,
    onUpdate: (List<UpdateRow>) -> Unit,
    onAllowInstalls: () -> Unit,
    onBack: () -> Unit,
    notifying: Boolean = false,
    onNotify: () -> Unit = {},
    onMarkCurrent: (List<UpdateRow>) -> Unit = {},
) {
    val rows = (view as? UpdatesView.Ready)?.rows.orEmpty()
    // Installed before Loadout kept track, and the project answered, so they can be taken as current.
    val markable = rows.filter { it.status == UpdateStatus.UNCHECKED && it.latest != null }
    val needsPermission = rows.any { installStates[it.emulator.name] == InstallState.NeedsPermission }
    val pending = rows.filter { it.status == UpdateStatus.AVAILABLE || it.status == UpdateStatus.UNCHECKED }
    val known = pending.count { it.status == UpdateStatus.AVAILABLE }
    val busy = rows.any { installStates[it.emulator.name]?.busy == true }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Updates", if (view is UpdatesView.Ready) "$known available" else "")
        Label(
            text = when {
                view is UpdatesView.Loading -> "Checking each project for a newer release…"
                needsPermission ->
                    "Android needs your OK before Loadout can install apps. Press Allow installs, switch Loadout on, then come back and press the update button again."
                else ->
                    "Android asks before each install, one at a time. An emulator installed before Loadout kept track " +
                        "has to be downloaded once to compare, or marked as current to skip that and be told about the next release."
            },
            size = 13.sp,
            color = if (needsPermission) Palette.Text else Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SetupRow(
                name = "Tell me when updates are out",
                value = if (notifying) "On · Loadout looks once a day and sends a notification" else "Off · press A to switch on",
                onClick = onNotify,
                modifier = Modifier.focusRequester(firstFocus),
                mark = if (notifying) RowMark.ON else RowMark.OFF,
            )
            if (view is UpdatesView.Ready && rows.isEmpty()) {
                Label(
                    "None of your selected systems has its emulator installed yet.",
                    size = 14.sp,
                    color = Palette.Muted,
                    modifier = Modifier.padding(12.dp),
                )
            }
            rows.forEach { row ->
                SetupRow(
                    name = row.name,
                    value = updateText(row, installStates[row.emulator.name], notices[row.emulator.name]),
                    onClick = { if (row in pending && !busy) onUpdate(listOf(row)) },
                    mark = if (row.status == UpdateStatus.CURRENT) RowMark.DONE else RowMark.NONE,
                )
            }
        }
        BottomBar {
            KeyHint("A", "Update one")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (needsPermission) {
                ActionButton(text = "Allow installs", onClick = onAllowInstalls, primary = true)
            }
            if (pending.isNotEmpty() && !busy) {
                ActionButton(
                    text = if (known == pending.size) "Update all ${pending.size}" else "Check and update ${pending.size}",
                    onClick = { onUpdate(pending) },
                    primary = !needsPermission,
                )
            }
            if (markable.isNotEmpty() && !busy) {
                ActionButton(text = "Mark ${markable.size} as current", onClick = { onMarkCurrent(markable) })
            }
            ActionButton(text = "Back", onClick = onBack)
        }
    }
}

// ---------------------------------------------------------------- Graphics drivers

@Composable
fun DriversScreen(
    view: DriversView,
    message: String?,
    working: String?,
    onDownload: (DriverRow) -> Unit,
    onBack: () -> Unit,
) {
    val ready = view as? DriversView.Ready
    val rows = ready?.rows.orEmpty()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Graphics drivers", ready?.gpu ?: "")
        Label(
            text = message ?: when (view) {
                DriversView.Loading -> "Reading the newest drivers…"
                is DriversView.Failed -> "Loadout couldn't read the driver list. ${view.message}"
                is DriversView.Ready ->
                    (if (view.gpu != null) "This device has an ${view.gpu}. " else "Loadout doesn't know this device's graphics chip, so check each driver's notes. ") +
                        "Drivers are saved to ${view.folder}. Loadout doesn't switch any emulator's driver: " +
                        "import the file in the emulator's own driver setting, and switch back there if a game looks wrong."
            },
            size = 13.sp,
            color = if (message != null) Palette.Text else Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            rows.forEachIndexed { index, row ->
                val fit = when (row.fit) {
                    DriverFit.LISTED -> "its notes name your chip · "
                    // Notes often name other chips in passing, which says nothing about this one.
                    DriverFit.OTHER, DriverFit.UNSAID -> ""
                }
                val state = when {
                    working == row.tag -> "downloading…"
                    row.saved -> "saved"
                    else -> "A to download"
                }
                SetupRow(
                    name = shorten(row.title),
                    value = fit + state,
                    onClick = { if (working == null && !row.saved) onDownload(row) },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
        BottomBar {
            KeyHint("A", "Download")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            ActionButton(
                text = "Back",
                onClick = onBack,
                modifier = if (rows.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

// ---------------------------------------------------------------- BIOS files

private fun biosText(row: BiosRow, included: Boolean): String {
    val need = if (row.required) "needed to play" else "optional"
    val emulator = when (row.standalone) {
        StandaloneState.PLACED -> " · in ${row.emulator}"
        StandaloneState.LOCKED -> " · ${row.emulator} needs wireless debugging"
        StandaloneState.NO_FOLDER -> " · open ${row.emulator} once, then come back"
        StandaloneState.CHOOSE -> " · pick it inside ${row.emulator}"
        StandaloneState.COPY, StandaloneState.NONE -> ""
    }
    if (row.importOnly) {
        // An emulator that already runs games has these inside it, where Loadout doesn't look.
        return if (row.status == BiosStatus.MISSING) {
            "none found outside ${row.emulator} · " + if (row.required) "needed unless ${row.emulator} already has them" else "optional"
        } else {
            "${plural(row.found, "file", "files")} found · import inside ${row.emulator}"
        }
    }
    return when (row.status) {
        BiosStatus.MISSING ->
            if (row.ownFolder) "none found outside ${row.emulator} · $need" else "none found · $need"
        BiosStatus.PARTIAL ->
            if (row.skipped > 0) "found, but another file has its name · left alone"
            else "${row.found} of ${row.needed} found · $need"
        BiosStatus.IN_PLACE -> "${plural(row.found, "file", "files")} · in place$emulator"
        BiosStatus.COPY ->
            if (included) "${plural(row.copies.size, "file", "files")} to copy$emulator" else "skipped · A to include"
    }
}

@Composable
fun BiosScreen(
    view: BiosView,
    message: String?,
    onApply: (List<BiosRow>) -> Unit,
    onBack: () -> Unit,
) {
    val ready = view as? BiosView.Ready
    val rows = ready?.rows.orEmpty()
    var skipped by remember(rows) { mutableStateOf(emptySet<String>()) }
    val toApply = rows.filter { it.status == BiosStatus.COPY && it.systemId !in skipped }
    val copyCount = toApply.sumOf { it.copies.size }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("BIOS files", if (ready != null) "$copyCount to copy" else "")
        Label(
            text = message ?: when (view) {
                BiosView.Loading -> "Looking for BIOS files on this device and its card…"
                BiosView.NoAccess -> "Loadout needs file access to look for BIOS files. Grant it on the first screen."
                BiosView.NoList -> "Loadout couldn't read its list of BIOS files, so it won't change anything."
                is BiosView.Ready ->
                    "BIOS folder: ${view.home}${if (view.homeExists) "" else " (will be created)"}. " +
                        (if (view.linked) "Wireless debugging is connected. " else "") +
                        "Files are recognised by their contents and copied, never moved or replaced. " +
                        "Loadout does not download BIOS files. Press A on a row to include or skip it."
            },
            size = 13.sp,
            color = if (message != null) Palette.Text else Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (ready != null && rows.isEmpty()) {
                Label(
                    "None of your selected systems uses a BIOS, keys or firmware.",
                    size = 14.sp,
                    color = Palette.Muted,
                    modifier = Modifier.padding(12.dp),
                )
            }
            rows.forEachIndexed { index, row ->
                val included = row.systemId !in skipped
                SetupRow(
                    name = row.title,
                    value = biosText(row, included),
                    onClick = {
                        if (row.status == BiosStatus.COPY) {
                            skipped = if (included) skipped + row.systemId else skipped - row.systemId
                        }
                    },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    mark = when (row.status) {
                        BiosStatus.COPY -> if (included) RowMark.ON else RowMark.OFF
                        BiosStatus.IN_PLACE -> RowMark.DONE
                        else -> RowMark.NONE
                    },
                )
                if (row.importOnly) {
                    val lines = when {
                        row.locations.isEmpty() -> listOf("${row.emulator} takes ${row.what}")
                        row.locations.size > 8 -> row.locations.take(7) + "and ${row.locations.size - 7} more"
                        else -> row.locations
                    }
                    for (line in lines) {
                        Label(
                            line,
                            size = 12.sp,
                            color = Palette.Muted,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 42.dp, end = 10.dp, bottom = 4.dp),
                        )
                    }
                }
                if (row.status == BiosStatus.COPY && included) {
                    val shown = row.copies.take(6)
                    for (copy in shown) {
                        Label(
                            "${copy.source.name} → ${copy.label}",
                            size = 12.sp,
                            color = Palette.Muted,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 42.dp, end = 10.dp, bottom = 4.dp),
                        )
                    }
                    if (row.copies.size > shown.size) {
                        Label(
                            "and ${row.copies.size - shown.size} more",
                            size = 12.sp,
                            color = Palette.Muted,
                            modifier = Modifier.padding(start = 42.dp, bottom = 6.dp),
                        )
                    }
                }
            }
        }
        BottomBar {
            KeyHint("A", "Toggle")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (toApply.isNotEmpty()) {
                ActionButton(
                    text = "Copy ${plural(copyCount, "file", "files")}",
                    onClick = { onApply(toApply) },
                    primary = true,
                )
            }
            ActionButton(
                text = "Back",
                onClick = onBack,
                modifier = if (rows.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

// ---------------------------------------------------------------- Wireless debugging guide

private val linkStepNames = listOf(
    LinkStep.NOTIFICATIONS to "Notifications",
    LinkStep.DEVELOPER to "Developer options",
    LinkStep.WIFI to "Wi-Fi",
    LinkStep.WIRELESS to "Wireless debugging",
    LinkStep.PAIR to "Pairing code",
    LinkStep.CONNECT to "Connect",
)

private fun linkHint(step: LinkStep, checks: LinkChecks, pairState: PairState, canToggle: Boolean, forSetup: Boolean = false): String = when (step) {
    LinkStep.DEVELOPER ->
        "Android hides Wireless debugging until Developer options are on. Press the button, find \"Build number\" and tap it 7 times until Android says you are a developer. " +
            "A Loadout notification repeats this while you are there; tap it to come back."
    LinkStep.WIFI -> "Wireless debugging only works on Wi-Fi. Press the button, connect to your Wi-Fi, then tap Loadout's notification to come back."
    LinkStep.WIRELESS ->
        if (canToggle) {
            "Loadout can switch Wireless debugging on for you."
        } else {
            "Press the button. Loadout opens Developer options at Wireless debugging: switch it on. When Android asks, tick \"Always allow on this network\" and tap Allow. Then tap Loadout's notification to come back."
        }
    LinkStep.NOTIFICATIONS ->
        "Some steps happen in Android's own settings, where Loadout can't show its screen. It guides you there with notifications, and asks for the pairing code in one. Allow notifications to continue."
    LinkStep.PAIR -> when (pairState) {
        is PairState.Failed -> "Pairing didn't finish: ${pairState.message} Press the button to try again."
        PairState.Searching, PairState.CodeNeeded, PairState.Pairing ->
            "Pairing is waiting. Open Wireless debugging in Developer options and tap \"Pair device with pairing code\", then answer Loadout's notification."
        else ->
            "Press the button. In Developer options, tap the words \"Wireless debugging\" (not the switch) to open it, then tap \"Pair device with pairing code\". Android shows a 6-digit code. " +
                "Swipe down from the top of the screen, tap \"Enter pairing code\" on Loadout's notification and type the code. Leave Android's code screen open while you type. Each of these is repeated in the notification."
    }
    LinkStep.CONNECT -> checks.error ?: "Connecting…"
    LinkStep.DONE ->
        (if (forSetup) {
            "Connected. Loadout can now install emulators without a prompt for each, and reach every emulator's folders."
        } else {
            "Connected. Loadout can now reach every emulator's settings."
        }) + when {
            !canToggle -> " Loadout couldn't get permission to switch Wireless debugging off by itself, so switch it off in Developer options when you are done."
            forSetup -> " It will switch Wireless debugging off again when the setup is finished or left."
            else -> " It will switch Wireless debugging off again when you leave this part of Loadout."
        }
}

private fun linkButton(step: LinkStep, canToggle: Boolean): String = when (step) {
    LinkStep.DEVELOPER -> "Open About"
    LinkStep.WIFI -> "Open Wi-Fi settings"
    LinkStep.WIRELESS -> if (canToggle) "Turn it on" else "Open Developer options"
    LinkStep.NOTIFICATIONS -> "Allow notifications"
    LinkStep.PAIR -> "Start pairing"
    LinkStep.CONNECT -> "Try again"
    LinkStep.DONE -> "Done"
}

@Composable
fun LinkScreen(
    checks: LinkChecks?,
    pairState: PairState,
    busy: Boolean,
    canToggle: Boolean,
    notDoneYet: Boolean,
    onAction: (LinkStep) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    forSetup: Boolean = false,
) {
    val step = checks?.let { LinkSteps.next(it) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(step) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Wireless debugging", if (step == LinkStep.DONE) "Connected" else "One-time setup")
        Label(
            text = if (forSetup) {
                "This lets Loadout install emulators without a prompt for each, and reach the folders Android keeps closed. You set it up once per device."
            } else {
                "This lets Loadout reach the settings folders Android keeps closed to other apps. You set it up once per device."
            },
            size = 13.sp,
            color = Palette.Muted,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (checks == null || step == null) {
                Label("Checking this device…", size = 14.sp, color = Palette.Muted, modifier = Modifier.padding(vertical = 12.dp))
            } else {
                val position = linkStepNames.indexOfFirst { it.first == step }.let { if (it < 0) linkStepNames.size else it }
                linkStepNames.forEachIndexed { index, (_, name) ->
                    val state = when {
                        index < position -> "done"
                        index == position -> if (busy) "checking…" else "do this now"
                        else -> "later"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(
                            "${index + 1}. $name",
                            size = 14.sp,
                            weight = if (index == position) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (index > position) Palette.Muted else Palette.Text,
                        )
                        Label(
                            state,
                            size = 13.sp,
                            color = if (index == position) Palette.Accent else Palette.Muted,
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .height(1.dp)
                        .background(Palette.Border),
                )
                if (notDoneYet && !busy) {
                    Label(
                        "Android still shows this step as not done. Try it once more.",
                        size = 14.sp,
                        color = Palette.Warn,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Label(linkHint(step, checks, pairState, canToggle, forSetup), size = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        BottomBar {
            KeyHint("A", "Select")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (step != null && step != LinkStep.DONE) {
                ActionButton(text = "Check again", onClick = onRefresh)
            }
            if (step != null) {
                ActionButton(
                    text = linkButton(step, canToggle),
                    onClick = { if (step == LinkStep.DONE) onBack() else onAction(step) },
                    primary = true,
                    modifier = Modifier.focusRequester(firstFocus),
                )
            }
            ActionButton(
                text = "Back",
                onClick = onBack,
                modifier = if (step == null) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

// ---------------------------------------------------------------- Crash report

@Composable
fun CrashScreen(report: String, onContinue: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { requestFocusSafely(focus) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Loadout closed unexpectedly last time", "")
        Label("Nothing was lost. A photo of this screen helps find the cause.", size = 13.sp, color = Palette.Muted)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Label(report, size = 11.sp)
        }
        BottomBar {
            Spacer(Modifier.weight(1f))
            ActionButton(text = "Continue", onClick = onContinue, primary = true, modifier = Modifier.focusRequester(focus))
        }
    }
}
