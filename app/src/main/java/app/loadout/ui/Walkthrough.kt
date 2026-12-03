package app.loadout.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.loadout.install.ApplyPlan
import app.loadout.install.BiosView
import app.loadout.install.EsdeView
import app.loadout.install.SettingsView
import app.loadout.install.WalkHookup
import app.loadout.install.WalkOutcome
import app.loadout.storage.BiosStatus
import app.loadout.storage.FoundBackup
import app.loadout.storage.RestoreRow
import app.loadout.storage.RestoreStatus
import app.loadout.storage.SettingsStatus
import app.loadout.storage.SetupFile
import app.loadout.storage.WalkKind
import app.loadout.storage.WalkStep

/** One thing a new device's setup can start from. backup: what would be restored with it. */
class WalkOption(val title: String, val detail: String, val setup: SetupFile?, val backup: FoundBackup?)

enum class WalkMark { DONE, ACTIVE, IDLE }

/** One emulator on the install step, with where its install stands in words. */
class WalkInstallRow(val name: String, val text: String, val mark: WalkMark)

/**
 * The frame of every walkthrough step: its title, a line of help, the list in a card, and a
 * bar whose lime button always does the next thing. focusKey: when it changes, the D-pad is
 * put back on that button.
 */
@Composable
private fun WalkFrame(
    step: WalkStep,
    title: String,
    intro: String,
    message: String?,
    body: @Composable ColumnScope.() -> Unit,
    bar: @Composable RowScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar(title, "Step ${step.number} of ${WalkStep.entries.size}")
        Label(message ?: intro, size = 13.sp, color = if (message != null) Palette.Text else Palette.Muted, maxLines = 3)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
            content = body,
        )
        BottomBar(bar)
    }
}

/** The button that does the next thing. It takes the D-pad whenever what it does changes. */
@Composable
private fun NextButton(text: String, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(text) { requestFocusSafely(focus) }
    ActionButton(text = text, onClick = onClick, primary = true, modifier = Modifier.focusRequester(focus))
}

/** How wireless debugging stands: never paired, paired but not connected, or connected. */
enum class LinkState { NONE, PAIRED, CONNECTED }

/**
 * The first step. Wireless debugging comes first, because with it Loadout can allow itself
 * the rest and install without a prompt for each app. byHand: the user chose to do without
 * it, and allows each thing in Android's settings.
 */
@Composable
fun WalkPermissionsScreen(
    link: LinkState,
    byHand: Boolean,
    files: Boolean,
    installs: Boolean,
    notifications: Boolean,
    working: String?,
    message: String?,
    onLink: () -> Unit,
    onByHand: () -> Unit,
    onFiles: () -> Unit,
    onInstalls: () -> Unit,
    onNotifications: () -> Unit,
    onNext: () -> Unit,
) {
    val connected = link == LinkState.CONNECTED
    WalkFrame(
        step = WalkStep.PERMISSIONS,
        title = "Get connected",
        intro = if (connected) {
            "Wireless debugging is connected. Loadout installs emulators through it with no prompt for each, and can reach the folders Android keeps closed."
        } else {
            "Pair wireless debugging once and Loadout can install emulators without a prompt for each, and reach the folders Android keeps closed. Or do without it and allow things by hand."
        },
        message = working ?: message,
        body = {
            SetupRow(
                name = "Wireless debugging",
                value = when {
                    connected -> "Connected"
                    link == LinkState.PAIRED -> "Paired, not connected · A to connect"
                    byHand -> "Skipped. Android will ask before each install · A to set it up after all"
                    else -> "Not set up · A to open the guide. It takes a minute or two and needs Wi-Fi"
                },
                onClick = { if (!connected && working == null) onLink() },
                mark = if (connected) RowMark.DONE else RowMark.OFF,
            )
            SetupRow(
                name = "Read and write files",
                value = when {
                    files -> "Allowed"
                    !byHand && !connected -> "Loadout allows this itself once connected"
                    else -> "To find your games, saves and BIOS files · A to allow"
                },
                onClick = { if (!files && working == null) onFiles() },
                mark = if (files) RowMark.DONE else RowMark.OFF,
            )
            SetupRow(
                name = "Install apps",
                value = when {
                    installs -> "Allowed"
                    connected -> "Not needed while connected"
                    !byHand -> "Loadout allows this itself once connected"
                    else -> "To install the emulators · A to allow"
                },
                onClick = { if (!installs && working == null) onInstalls() },
                mark = if (installs) RowMark.DONE else if (connected) RowMark.NONE else RowMark.OFF,
            )
            SetupRow(
                name = "Notifications",
                value = if (notifications) "Allowed" else "Optional. For the pairing code and update notices · A to allow",
                onClick = { if (!notifications && working == null) onNotifications() },
                mark = if (notifications) RowMark.DONE else RowMark.OFF,
            )
        },
        bar = {
            KeyHint("A", "Open")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            when {
                working != null -> {}
                !byHand && !connected -> {
                    ActionButton(text = "Do it by hand", onClick = onByHand)
                    NextButton(if (link == LinkState.PAIRED) "Connect wireless debugging" else "Set up wireless debugging", onLink)
                }
                !files -> NextButton("Allow file access", onFiles)
                !installs && !connected -> NextButton("Allow installs", onInstalls)
                else -> NextButton("Next: Choose a setup", onNext)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WalkSetupScreen(
    options: List<WalkOption>,
    picked: Int,
    kinds: List<WalkKind>,
    offKinds: Set<String>,
    onPick: (Int) -> Unit,
    onToggleKind: (String) -> Unit,
    onNext: () -> Unit,
    zips: List<Pair<String, String>> = emptyList(),
    message: String? = null,
    onUnpack: (Int) -> Unit = {},
    apps: List<Pair<String, String>> = emptyList(),
    appsOn: Set<String> = emptySet(),
    onToggleApp: (String) -> Unit = {},
) {
    WalkFrame(
        step = WalkStep.SETUP,
        title = "Choose a setup",
        intro = if (options.size > 1) {
            "Loadout found a saved setup. Using it brings over the same systems and the same emulator for each."
        } else {
            "No saved setup was found on the card or this device. On your old device, run Back up first, then put its card in here."
        },
        message = message,
        body = {
            // A backup that arrived as one file has to be unpacked before it can be used.
            zips.forEachIndexed { index, (name, detail) ->
                SetupRow(name = "Zip file · $name", value = detail, onClick = { onUnpack(index) }, mark = RowMark.NONE)
            }
            options.forEachIndexed { index, option ->
                SetupRow(
                    name = option.title,
                    value = option.detail,
                    onClick = { onPick(index) },
                    mark = if (index == picked) RowMark.ON else RowMark.OFF,
                )
                if (index == picked && kinds.isNotEmpty()) {
                    Label(
                        "From its backup. Untick what you don't want brought over.",
                        size = 12.sp,
                        color = Palette.Muted,
                        maxLines = 2,
                        modifier = Modifier.padding(start = 42.dp, end = 10.dp, bottom = 6.dp),
                    )
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 42.dp, end = 8.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (kind in kinds) {
                            Chip(
                                text = "${kind.kind.title} · ${sizeText(kind.bytes)}",
                                on = kind.kind.id !in offKinds,
                                onClick = { onToggleKind(kind.kind.id) },
                            )
                        }
                    }
                }
            }
            // The apps that are not emulators: PC game launchers and tools, by id and name.
            if (apps.isNotEmpty()) {
                Label(
                    "Apps to install as well. Tick the ones you want on this handheld.",
                    size = 12.sp,
                    color = Palette.Muted,
                    maxLines = 2,
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
                )
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for ((id, name) in apps) {
                        Chip(text = name, on = id in appsOn, onClick = { onToggleApp(id) })
                    }
                }
            }
        },
        bar = {
            KeyHint("A", "Choose")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            NextButton("Next: Install", onNext)
        },
    )
}

@Composable
private fun InstallLine(row: WalkInstallRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            when (row.mark) {
                WalkMark.DONE -> CheckMark(color = Palette.Accent, size = 16.dp)
                else -> Box(
                    Modifier
                        .size(14.dp)
                        .border(2.dp, if (row.mark == WalkMark.ACTIVE) Palette.Accent else Palette.BorderStrong, RoundedCornerShape(7.dp)),
                )
            }
        }
        Label(row.name, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        Label(row.text, size = 12.sp, color = if (row.mark == WalkMark.ACTIVE) Palette.Accent else Palette.Muted, maxLines = 1)
    }
}

/** busy: something is downloading or waiting for Android's prompt. left: how many are not installed yet. */
@Composable
fun WalkInstallScreen(
    rows: List<WalkInstallRow>,
    busy: Boolean,
    needsPermission: Boolean,
    canRetry: Boolean,
    onAllow: () -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    quiet: Boolean = false,
) {
    val installed = rows.count { it.mark == WalkMark.DONE }
    val left = rows.size - installed
    WalkFrame(
        step = WalkStep.INSTALL,
        title = "Install emulators",
        intro = when {
            rows.isEmpty() -> "This setup has no systems in it, so there is nothing to install."
            needsPermission -> "Android needs your OK before Loadout can install apps. Press Allow installs, switch Loadout on, then come back."
            quiet -> "$installed of ${rows.size} installed. They go in through wireless debugging, so Android doesn't ask about each one."
            else -> "$installed of ${rows.size} installed. Android asks before each one; Loadout brings up the next as soon as you answer."
        },
        message = null,
        body = {
            if (rows.isNotEmpty()) {
                Meter(
                    fraction = installed.toFloat() / rows.size,
                    over = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
            // Two columns, so a whole setup fits on the screen without scrolling.
            val half = (rows.size + 1) / 2
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) { rows.take(half).forEach { InstallLine(it) } }
                Column(Modifier.weight(1f)) { rows.drop(half).forEach { InstallLine(it) } }
            }
        },
        bar = {
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            when {
                needsPermission -> {
                    ActionButton(text = "Skip ahead", onClick = onNext)
                    NextButton("Allow installs", onAllow)
                }
                busy -> {
                    Label("Installing · $left left", size = 13.sp, color = Palette.Muted, maxLines = 1)
                    ActionButton(text = "Skip ahead", onClick = onNext)
                }
                else -> {
                    if (canRetry) ActionButton(text = "Try $left again", onClick = onRetry)
                    NextButton("Next: Restore", onNext)
                }
            }
        },
    )
}

private fun restoreText(row: RestoreRow, replace: Boolean): String = when (row.status) {
    RestoreStatus.READY -> {
        val copy = row.fresh.size + if (replace) row.differing.size else 0
        val kept = if (replace) 0 else row.differing.size
        listOfNotNull(
            if (copy > 0) plural(copy, "file", "files") + " to copy" else null,
            if (kept > 0) plural(kept, "file", "files") + " kept as this device has them" else null,
        ).joinToString(" · ").ifEmpty { "nothing to copy" }
    }
    RestoreStatus.IN_PLACE -> "already here"
    RestoreStatus.NOT_INSTALLED -> "not installed, so skipped"
    RestoreStatus.NO_FOLDER -> "has to be opened once first"
    RestoreStatus.LOCKED -> "closed by Android, needs wireless debugging"
    RestoreStatus.NO_VOLUME -> "its card isn't in this device"
}

/**
 * hasBackup: false when the chosen setup came with none. toOpen: emulators that have made no
 * folder yet. count: files that restoring would copy now. differing: files this device has
 * with other contents.
 */
@Composable
fun WalkRestoreScreen(
    hasBackup: Boolean,
    from: String,
    loading: Boolean,
    rows: List<RestoreRow>,
    toOpen: List<String>,
    count: Int,
    differing: Int,
    replace: Boolean,
    working: String?,
    message: String?,
    onOpen: (String) -> Unit,
    onReplace: () -> Unit,
    onRestore: () -> Unit,
    onNext: () -> Unit,
) {
    WalkFrame(
        step = WalkStep.RESTORE,
        title = "Restore saves and settings",
        intro = when {
            !hasBackup -> "No backup came with this setup, so there is nothing to restore."
            loading -> "Comparing the backup with this device…"
            toOpen.isNotEmpty() ->
                "An emulator only makes its folders the first time it runs. Open each one, close it again, and come back here."
            count > 0 -> "From $from. Files are copied into each emulator's own folder. Nothing in the backup is changed."
            else -> "Everything in the backup that belongs on this device is in place."
        },
        message = working ?: message,
        body = {
            if (differing > 0) {
                SetupRow(
                    name = "Files that differ on this device",
                    value = if (replace) {
                        "${plural(differing, "file", "files")} replaced with the backup's, each kept beside it first · A to keep this device's"
                    } else {
                        "${plural(differing, "file", "files")} kept as this device has them · A to use the backup's"
                    },
                    onClick = { if (working == null) onReplace() },
                    mark = if (replace) RowMark.ON else RowMark.OFF,
                )
            }
            for (row in rows) {
                SetupRow(
                    name = "${row.emulator} · ${row.kind.title}",
                    value = restoreText(row, replace),
                    onClick = { if (row.status == RestoreStatus.NO_FOLDER && working == null) onOpen(row.emulator) },
                    mark = if (row.status == RestoreStatus.IN_PLACE) RowMark.DONE else RowMark.NONE,
                )
            }
        },
        bar = {
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            when {
                working != null -> {}
                !hasBackup || loading -> NextButton("Next: Apply settings", onNext)
                toOpen.isNotEmpty() -> {
                    ActionButton(text = "Skip ahead", onClick = onNext)
                    if (count > 0) ActionButton(text = "Restore ${plural(count, "file", "files")}", onClick = onRestore)
                    NextButton("Open ${toOpen.first()}") { onOpen(toOpen.first()) }
                }
                count > 0 -> {
                    ActionButton(text = "Skip ahead", onClick = onNext)
                    NextButton("Restore ${plural(count, "file", "files")}", onRestore)
                }
                else -> NextButton("Next: Apply settings", onNext)
            }
        },
    )
}

private fun esdeText(plan: ApplyPlan): Pair<String, Boolean> = when (plan.esde) {
    is EsdeView.Ready -> {
        val parts = listOfNotNull(
            if (plan.esdeRows.isNotEmpty()) plural(plan.esdeRows.size, "system", "systems") + " to point at your emulators" else null,
            plan.theme?.let { "the downloaded theme switched on" },
        )
        if (parts.isEmpty()) "Already launches your emulators" to false else parts.joinToString(" · ") to true
    }
    EsdeView.NotInstalled -> "ES-DE isn't installed, so this is skipped" to false
    EsdeView.NoDataFolder, EsdeView.NoSystemList -> "Open ES-DE once and point it at your games first, so this is skipped" to false
    EsdeView.Loading -> "Reading…" to false
}

private fun biosText(plan: ApplyPlan): Pair<String, Boolean> = when (val bios = plan.bios) {
    is BiosView.Ready -> {
        val absent = bios.rows.count { it.required && !it.importOnly && it.status == BiosStatus.MISSING }
        val parts = listOfNotNull(
            if (plan.biosFiles > 0) plural(plan.biosFiles, "file", "files") + " to copy for " + plural(plan.biosRows.size, "system", "systems") else null,
            if (absent > 0) plural(absent, "system has", "systems have") + " none on the card" else null,
        )
        parts.joinToString(" · ").ifEmpty { "Every file found is in place" } to (plan.biosFiles > 0)
    }
    BiosView.NoAccess -> "Needs file access, so this is skipped" to false
    BiosView.NoList -> "Loadout's BIOS list couldn't be read, so this is skipped" to false
    BiosView.Loading -> "Reading…" to false
}

private fun settingsText(plan: ApplyPlan): Pair<String, Boolean> = when (val settings = plan.settings) {
    is SettingsView.Ready -> {
        val unopened = settings.rows.count { it.status == SettingsStatus.NO_FOLDER }
        val closed = settings.rows.count { it.status == SettingsStatus.LOCKED }
        val parts = listOfNotNull(
            if (plan.settingsFiles > 0) {
                plural(plan.settingsFiles, "file", "files") + " to update in " + plural(plan.settingsRows.size, "emulator", "emulators")
            } else {
                null
            },
            if (unopened > 0) "$unopened not opened yet" else null,
            if (closed > 0) "$closed closed by Android" else null,
        )
        parts.joinToString(" · ").ifEmpty { "Every emulator already matches" } to (plan.settingsFiles > 0)
    }
    SettingsView.NoTemplates -> "Loadout's settings couldn't be read, so this is skipped" to false
    SettingsView.Loading -> "Reading…" to false
}

/** off: the parts switched off, by WalkHookup's names. count: how many things applying would write. */
@Composable
fun WalkApplyScreen(
    plan: ApplyPlan?,
    off: Set<String>,
    count: Int,
    working: String?,
    message: String?,
    onToggle: (String) -> Unit,
    onApply: () -> Unit,
    onNext: () -> Unit,
) {
    // Nothing to write at all, as on a device that is already set up.
    val nothing = plan != null && plan.count(emptySet()) == 0
    WalkFrame(
        step = WalkStep.APPLY,
        title = if (nothing) "Nothing to apply" else "Apply everything",
        intro = when {
            plan == null -> "Reading ES-DE, the BIOS files and each emulator's settings…"
            nothing -> "Everything here is already in place, so there is nothing to write."
            else -> "One press writes all of this. Any file Loadout changes is first kept beside it as a backup."
        },
        message = working ?: message,
        body = {
            if (plan != null) {
                val parts = listOf(
                    Triple(WalkHookup.ESDE, "ES-DE", esdeText(plan)),
                    Triple(WalkHookup.BIOS, "BIOS files", biosText(plan)),
                    Triple(WalkHookup.SETTINGS, "Emulator settings", settingsText(plan)),
                )
                for ((key, name, text) in parts) {
                    val (detail, hasWork) = text
                    SetupRow(
                        name = name,
                        value = detail,
                        onClick = { if (hasWork && working == null) onToggle(key) },
                        mark = when {
                            !hasWork -> RowMark.NONE
                            key in off -> RowMark.OFF
                            else -> RowMark.ON
                        },
                    )
                }
                SetupRow(
                    name = "RetroArch",
                    value = "Hotkeys, menu look, shaders and overlays come over with the restored settings",
                    onClick = {},
                    mark = RowMark.NONE,
                )
            }
        },
        bar = {
            if (!nothing) KeyHint("A", "Tick or untick")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            when {
                working != null -> {}
                plan != null && count > 0 -> {
                    ActionButton(text = "Skip ahead", onClick = onNext)
                    NextButton("Apply ${plural(count, "change", "changes")}", onApply)
                }
                else -> NextButton("Next: Finish", onNext)
            }
        },
    )
}

@Composable
private fun OutcomeCard(title: String, lines: List<String>, done: Boolean, empty: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Label(title, size = 13.sp, color = if (done) Palette.Muted else Palette.Warn, weight = FontWeight.SemiBold, maxLines = 1)
        if (lines.isEmpty()) Label(empty, size = 13.sp, color = Palette.Muted, maxLines = 3)
        for (line in lines) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    if (done) {
                        CheckMark(color = Palette.Accent, size = 15.dp)
                    } else {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Palette.Warn),
                        )
                    }
                }
                Label(line, size = 13.sp, maxLines = 4, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** times: how long the walkthrough took, in words. hasEsde: ES-DE is installed, so it can be opened. */
@Composable
fun WalkDoneScreen(
    device: String,
    outcome: WalkOutcome?,
    times: String,
    hasEsde: Boolean,
    onOpenEsde: () -> Unit,
    onLeave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("This $device is set up", "Step ${WalkStep.FINISH.number} of ${WalkStep.entries.size}")
        Label(if (outcome == null) "Taking a last look at the device…" else times, size = 13.sp, color = Palette.Muted, maxLines = 2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutcomeCard("Done", outcome?.done.orEmpty(), done = true, empty = if (outcome == null) "" else "Nothing yet.", modifier = Modifier.weight(1f))
            OutcomeCard(
                "Still needs you",
                outcome?.needsYou.orEmpty(),
                done = false,
                empty = if (outcome == null) "" else "Nothing. Everything Loadout looks after is in place.",
                modifier = Modifier.weight(1f),
            )
        }
        BottomBar {
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (hasEsde) {
                ActionButton(text = "All of Loadout", onClick = onLeave)
                NextButton("Open ES-DE", onOpenEsde)
            } else {
                NextButton("All of Loadout", onLeave)
            }
        }
    }
}
