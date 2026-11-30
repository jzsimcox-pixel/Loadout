package app.loadout.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.loadout.install.BackupHookup
import app.loadout.install.BackupView
import app.loadout.install.RestoreView
import app.loadout.storage.BackupKind
import app.loadout.storage.BackupPlanner
import app.loadout.storage.FoundBackup
import app.loadout.storage.RestorePlanner
import app.loadout.storage.RestoreRow
import app.loadout.storage.RestoreStatus

@Composable
private fun Detail(text: String, maxLines: Int = 2) {
    Label(
        text,
        size = 12.sp,
        color = Palette.Muted,
        maxLines = maxLines,
        modifier = Modifier.padding(start = 22.dp, end = 10.dp, bottom = 4.dp),
    )
}

private fun names(list: List<String>, limit: Int = 8): String =
    if (list.size > limit) list.take(limit - 1).joinToString(", ") + " and ${list.size - limit + 1} more" else list.joinToString(", ")

// ---------------------------------------------------------------- Back up

/**
 * place: which of the view's places the backup goes to. off: the kinds left out.
 * offParts: single emulators (or BIOS files) left out of a kind that is otherwise included.
 * working: what a running backup is doing, when one is running.
 */
@Composable
fun BackupScreen(
    view: BackupView,
    place: Int,
    off: Set<String>,
    offParts: Set<String>,
    working: String?,
    message: String?,
    onPlace: () -> Unit,
    onToggle: (BackupKind) -> Unit,
    onTogglePart: (BackupKind, String) -> Unit,
    onBackUp: () -> Unit,
    onRestore: (FoundBackup) -> Unit,
    onSetUpLink: () -> Unit,
    onBack: () -> Unit,
) {
    val ready = view as? BackupView.Ready
    val target = ready?.places?.getOrNull(place)
    val groups = if (ready != null && target != null) BackupHookup.groups(ready, target) else emptyList()
    val chosen = BackupPlanner.chosen(groups, off, offParts)
    val bytes = chosen.sumOf { it.size }
    val files = chosen.size
    val needsLink = ready != null && !ready.linked && ready.plan.locked.isNotEmpty()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Back up and restore", if (ready != null) "${sizeText(bytes)} chosen" else "")
        Label(
            text = working ?: message ?: when (view) {
                BackupView.Loading -> "Looking through your emulators' folders…"
                BackupView.NoAccess -> "Loadout needs file access to back anything up. Grant it on the first screen."
                BackupView.NoMap -> "Loadout couldn't read its list of emulator folders, so it won't copy anything."
                is BackupView.Ready ->
                    (if (view.linked) "Wireless debugging is connected. " else "") +
                        "Close the emulators first, so their files are complete. Everything is copied into a new folder; " +
                        "the originals stay where they are. Games are not included. Press A on a row to include it or leave it out."
            },
            size = 13.sp,
            color = if (working != null || message != null) Palette.Text else Palette.Muted,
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
            if (ready != null && target != null) {
                SetupRow(
                    name = "Save to",
                    value = "${target.label} · ${sizeText(target.free)} free" + if (ready.places.size > 1) " · A to switch" else "",
                    onClick = { if (working == null) onPlace() },
                    modifier = Modifier.focusRequester(firstFocus),
                )
                Detail("${target.root.path}/Loadout/Backup", maxLines = 1)
                for (group in groups) {
                    val on = group.kind.id !in off
                    val mine = chosen.filter { it.kind == group.kind }
                    SetupRow(
                        name = group.kind.title,
                        value = if (on) {
                            "${plural(mine.size, "file", "files")} · ${sizeText(mine.sumOf { it.size })} · A to leave out"
                        } else {
                            "left out · ${sizeText(group.bytes)} · A to include"
                        },
                        onClick = { if (working == null) onToggle(group.kind) },
                    )
                    when (group.kind) {
                        BackupKind.BIOS -> Detail("Files that are not on ${if (target.removable) "the card" else "this handheld"} yet.")
                        BackupKind.OTHER -> Detail("Everything else in the emulators' folders, such as installed updates and add-on content.")
                        else -> {}
                    }
                    // A kind that is included opens up, so single emulators can be left out of it.
                    if (on) {
                        for (part in group.parts) {
                            val included = BackupPlanner.partKey(group.kind, part.name) !in offParts
                            SetupRow(
                                name = part.name,
                                value = if (included) "${sizeText(part.bytes)} · ${plural(part.files, "file", "files")}" else "left out · A to include",
                                onClick = { if (working == null) onTogglePart(group.kind, part.name) },
                                modifier = Modifier.padding(start = 20.dp),
                            )
                        }
                    }
                }
                if (groups.none { it.kind == BackupKind.BIOS } && ready.bios.isNotEmpty()) {
                    Detail("BIOS, keys and firmware: every file Loadout found is already on ${if (target.removable) "the card" else "this handheld"}.")
                }
                if (ready.plan.nothing.isNotEmpty()) Detail("Nothing found for: ${names(ready.plan.nothing)}")
                if (ready.plan.locked.isNotEmpty()) Detail("Closed by Android, needs wireless debugging: ${names(ready.plan.locked)}")
                for (note in ready.plan.notes) Detail(note)
                for (backup in ready.backups) {
                    val entries = backup.manifest.entries
                    SetupRow(
                        name = "Restore the ${backup.manifest.device} backup",
                        value = "${backup.manifest.savedOn} · ${plural(entries.sumOf { it.files }, "file", "files")} · A to open",
                        onClick = { if (working == null) onRestore(backup) },
                    )
                    Detail(backup.dir.path, maxLines = 1)
                }
            }
        }
        BottomBar {
            KeyHint("A", "Include or leave out")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (working == null) {
                if (needsLink) ActionButton(text = "Set up wireless debugging", onClick = onSetUpLink, primary = files == 0)
                if (files > 0) ActionButton(text = "Back up ${sizeText(bytes)}", onClick = onBackUp, primary = true)
                ActionButton(
                    text = "Back",
                    onClick = onBack,
                    modifier = if (ready == null) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Restore

private fun restoreText(row: RestoreRow, included: Boolean, replace: Boolean): String = when (row.status) {
    RestoreStatus.NOT_INSTALLED -> "${row.emulator} isn't installed"
    RestoreStatus.NO_FOLDER -> "open ${row.emulator} once, then come back"
    RestoreStatus.LOCKED -> "Android keeps this folder closed · needs wireless debugging"
    RestoreStatus.NO_VOLUME -> "these came from a card that isn't in this device"
    RestoreStatus.IN_PLACE -> "already here · ${plural(row.same, "file", "files")}"
    RestoreStatus.READY ->
        if (!included) {
            "skipped · A to include"
        } else {
            listOfNotNull(
                "${row.fresh.size} to copy".takeIf { row.fresh.isNotEmpty() },
                when {
                    row.differing.isEmpty() -> null
                    replace -> "${row.differing.size} to replace"
                    row.differing.size == 1 -> "1 differs here and stays"
                    else -> "${row.differing.size} differ here and stay"
                },
                "${row.same} already here".takeIf { row.same > 0 },
            ).joinToString(" · ")
        }
}

/** replace: files that differ on this device are replaced with the backup's. */
@Composable
fun RestoreScreen(
    view: RestoreView,
    replace: Boolean,
    working: String?,
    message: String?,
    onReplace: () -> Unit,
    onApply: (List<RestoreRow>) -> Unit,
    onSetUpLink: () -> Unit,
    onBack: () -> Unit,
) {
    val ready = view as? RestoreView.Ready
    val rows = ready?.rows.orEmpty()
    var skipped by remember(rows) { mutableStateOf(emptySet<String>()) }
    val toApply = rows.filter { it.status == RestoreStatus.READY && it.key !in skipped }
    val count = RestorePlanner.count(toApply, replace)
    val differing = toApply.sumOf { it.differing.size }
    val needsLink = ready != null && !ready.linked && rows.any { it.status == RestoreStatus.LOCKED }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar("Restore", if (ready != null) "${plural(count, "file", "files")} to write" else "")
        Label(
            text = working ?: message ?: when (view) {
                RestoreView.Loading -> "Comparing the backup with this device…"
                is RestoreView.Ready ->
                    "From the ${view.backup.manifest.device}, saved ${view.backup.manifest.savedOn}. " +
                        (if (view.linked) "Wireless debugging is connected. " else "") +
                        "Close the emulators first. Files this device doesn't have are copied in; nothing is replaced unless you choose that below. " +
                        (if (view.biosFiles > 0) "The backup also holds ${plural(view.biosFiles, "BIOS, key or firmware file", "BIOS, key or firmware files")}: open BIOS files to put them in place. " else "") +
                        "Press A on a row to include or skip it."
            },
            size = 13.sp,
            color = if (working != null || message != null) Palette.Text else Palette.Muted,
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
                    "This backup holds nothing that is restored here.",
                    size = 14.sp,
                    color = Palette.Muted,
                    modifier = Modifier.padding(12.dp),
                )
            }
            if (differing > 0) {
                SetupRow(
                    name = "Files that differ on this device",
                    value = if (replace) "replace with the backup's · A to keep this device's" else "keep this device's · A to replace them",
                    onClick = { if (working == null) onReplace() },
                    modifier = Modifier.focusRequester(firstFocus),
                )
                Detail(
                    if (replace) {
                        "${plural(differing, "file", "files")} will be replaced. This device's copy of each is kept beside it, ending in .loadout-backup."
                    } else {
                        "${plural(differing, "file", "files")}, such as settings an emulator made when it first opened. They stay as they are."
                    },
                )
            }
            rows.forEachIndexed { index, row ->
                val included = row.key !in skipped
                SetupRow(
                    name = "${row.emulator} · ${row.kind.title}",
                    value = restoreText(row, included, replace),
                    onClick = {
                        if (working == null && row.status == RestoreStatus.READY) {
                            skipped = if (included) skipped + row.key else skipped - row.key
                        }
                    },
                    modifier = if (index == 0 && differing == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
                if (row.status == RestoreStatus.READY && included) {
                    for (folder in row.folders.distinct().take(2)) Detail("to $folder", maxLines = 1)
                }
            }
        }
        BottomBar {
            KeyHint("A", "Include or skip")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (working == null) {
                if (needsLink) ActionButton(text = "Set up wireless debugging", onClick = onSetUpLink, primary = count == 0)
                if (count > 0) ActionButton(text = "Restore ${plural(count, "file", "files")}", onClick = { onApply(toApply) }, primary = true)
                ActionButton(
                    text = "Back",
                    onClick = onBack,
                    modifier = if (rows.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}
