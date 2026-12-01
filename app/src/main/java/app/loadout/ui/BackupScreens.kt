package app.loadout.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.loadout.install.BackupHookup
import app.loadout.install.BackupView
import app.loadout.storage.ZippedBackup
import app.loadout.install.BackupPlace
import app.loadout.install.RestoreView
import app.loadout.storage.BackupKind
import app.loadout.storage.BackupPlanner
import app.loadout.storage.FoundBackup
import app.loadout.storage.RestorePlanner
import app.loadout.storage.RestoreRow
import app.loadout.storage.RestoreStatus

/** A muted line under a row. start lines it up with the row's title. */
@Composable
private fun Detail(text: String, maxLines: Int = 2, start: Dp = 12.dp) {
    Label(
        text,
        size = 12.sp,
        color = Palette.Muted,
        maxLines = maxLines,
        modifier = Modifier.padding(start = start, end = 10.dp, bottom = 4.dp),
    )
}

/** Where the title of a row with a tick mark begins. */
private val MarkedStart = 42.dp

private fun names(list: List<String>, limit: Int = 8): String =
    if (list.size > limit) list.take(limit - 1).joinToString(", ") + " and ${list.size - limit + 1} more" else list.joinToString(", ")

// ---------------------------------------------------------------- Back up

/** What can be done with a finished backup, or with one packed into a zip file. */
class BackupActions(
    val onCopy: (FoundBackup, BackupPlace) -> Unit,
    val onExport: (FoundBackup) -> Unit,
    val onDelete: (FoundBackup) -> Unit,
    val onUnpack: (ZippedBackup, BackupPlace) -> Unit,
    val onSend: (ZippedBackup) -> Unit,
    val onDeleteZip: (ZippedBackup) -> Unit,
)

/** One kind of file as a card with a tick box. onMore opens or closes its list of parts. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TickRow(
    on: Boolean,
    title: String,
    detail: String,
    files: String,
    size: String,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (onMore != null && event.key == Key.ButtonX && event.type == KeyEventType.KeyUp) {
                    onMore()
                    true
                } else {
                    false
                }
            }
            .clip(shape)
            .background(Palette.Surface)
            .border(2.dp, if (focused) Palette.Text else Color.Transparent, shape)
            .combinedClickable(onClick = onClick, onLongClick = onMore)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TickBox(on)
        Label(title, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1)
        Label(detail, size = 12.sp, color = Palette.Muted, maxLines = 1, modifier = Modifier.weight(1f))
        Label(files, size = 12.sp, color = Palette.Muted, maxLines = 1)
        Box(Modifier.width(72.dp), contentAlignment = Alignment.CenterEnd) {
            Label(size, size = 14.sp, color = if (on) Palette.Text else Palette.Muted, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** A card of rows that each do one thing, such as saving this device's setup. focus: given to the first row. */
@Composable
private fun SetupRows(rows: List<Triple<String, String, () -> Unit>>, enabled: Boolean, focus: FocusRequester?) {
    if (rows.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        rows.forEachIndexed { index, (name, value, run) ->
            SetupRow(
                name = name,
                value = value,
                onClick = { if (enabled) run() },
                modifier = if (index == 0 && focus != null) Modifier.focusRequester(focus) else Modifier,
            )
        }
    }
}

private fun kindDetail(kind: BackupKind, parts: Int, onCard: Boolean): String = when (kind) {
    BackupKind.SAVES -> "Your progress in every game"
    BackupKind.STATES -> plural(parts, "emulator", "emulators")
    BackupKind.SETTINGS -> "Controls, graphics and per-game settings"
    BackupKind.BIOS -> "Only what isn't on ${if (onCard) "the card" else "this handheld"} yet"
    BackupKind.OTHER -> "Installed updates and add-on content"
}

/**
 * place: which of the view's places the backup goes to. off: the kinds left out.
 * offParts: single emulators (or BIOS files) left out of a kind that is otherwise included.
 * working: what a running backup is doing, when one is running.
 * saveRows, useRows: rows for saving this device's list of systems, and for taking up one
 *   saved by another device. They sit under the Back up and the Restore tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(
    view: BackupView,
    place: Int,
    off: Set<String>,
    offParts: Set<String>,
    working: String?,
    message: String?,
    onPlace: (Int) -> Unit,
    onToggle: (BackupKind) -> Unit,
    onTogglePart: (BackupKind, String) -> Unit,
    onBackUp: () -> Unit,
    onRestore: (FoundBackup) -> Unit,
    onSetUpLink: () -> Unit,
    onBack: () -> Unit,
    saveRows: List<Triple<String, String, () -> Unit>> = emptyList(),
    useRows: List<Triple<String, String, () -> Unit>> = emptyList(),
    actions: BackupActions? = null,
) {
    val ready = view as? BackupView.Ready
    val target = ready?.places?.getOrNull(place)
    val groups = if (ready != null && target != null) BackupHookup.groups(ready, target) else emptyList()
    val chosen = BackupPlanner.chosen(groups, off, offParts)
    val bytes = chosen.sumOf { it.size }
    val files = chosen.size
    val free = target?.free ?: 0L
    // A little room is kept spare, so the card is never filled to the last byte.
    val over = target != null && bytes + 50_000_000L > free
    val needsLink = ready != null && !ready.linked && ready.plan.locked.isNotEmpty()
    // 0 is the Back up tab, 1 the Restore tab.
    var tab by remember { mutableStateOf(0) }
    // The kinds whose list of emulators is open.
    var opened by remember { mutableStateOf(emptySet<String>()) }
    // On the Restore tab: the backup whose actions are showing, and the one asked to be deleted.
    var managing by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view, tab) { requestFocusSafely(firstFocus) }
    val nothingToFocus = ready == null || (tab == 0 && groups.isEmpty()) ||
        (tab == 1 && ready.backups.isEmpty() && ready.zips.isEmpty() && useRows.isEmpty())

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
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(if (tab == 0) "Back up" else "Restore", size = 22.sp, weight = FontWeight.Bold)
            Segmented(listOf("Back up", "Restore"), tab, { if (working == null) tab = it })
        }
        Label(
            text = working ?: message ?: when (view) {
                BackupView.Loading -> "Looking through your emulators' folders…"
                BackupView.NoAccess -> "Loadout needs file access to back anything up. Grant it on the Device screen."
                BackupView.NoMap -> "Loadout couldn't read its list of emulator folders, so it won't copy anything."
                is BackupView.Ready ->
                    (if (view.linked) "Wireless debugging is connected. " else "") +
                        if (tab == 0) {
                            "Close the emulators first. Originals are never changed, and games are not included."
                        } else {
                            "Backups found on this handheld and its card. Press A on one to restore, copy, send or delete it."
                        }
            },
            size = 13.sp,
            color = if (working != null || message != null) Palette.Text else Palette.Muted,
        )
        if (tab == 0 && ready != null && target != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Save to", size = 13.sp, color = Palette.Muted)
                    Segmented(ready.places.map { it.label }, place, { if (working == null) onPlace(it) }, track = Palette.Bg)
                }
                Column(modifier = Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Label(
                            if (over) "${sizeText(bytes)} won't fit" else "${sizeText(bytes)} chosen",
                            size = 13.sp,
                            color = if (over) Palette.Warn else Palette.Text,
                            weight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Label("${sizeText(free)} free", size = 12.sp, color = Palette.Muted, maxLines = 1)
                    }
                    Meter(if (free > 0) bytes.toFloat() / free.toFloat() else 1f, over, Modifier.fillMaxWidth())
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (tab == 0 && ready != null && target != null) {
                groups.forEachIndexed { index, group ->
                    val on = group.kind.id !in off
                    val mine = chosen.filter { it.kind == group.kind }
                    val parts = group.parts
                    TickRow(
                        on = on,
                        title = group.kind.title,
                        detail = kindDetail(group.kind, parts.size, target.removable),
                        files = plural(if (on) mine.size else group.items.size, "file", "files"),
                        size = sizeText(if (on) mine.sumOf { it.size } else group.bytes),
                        onClick = { if (working == null) onToggle(group.kind) },
                        onMore = {
                            if (on) opened = if (group.kind.id in opened) opened - group.kind.id else opened + group.kind.id
                        },
                        modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                    // An included kind opens up, so single emulators can be left out of it.
                    if (on && group.kind.id in opened) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 46.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (part in parts) {
                                Chip(
                                    text = "${part.name} · ${sizeText(part.bytes)}",
                                    on = BackupPlanner.partKey(group.kind, part.name) !in offParts,
                                    onClick = { if (working == null) onTogglePart(group.kind, part.name) },
                                )
                            }
                        }
                    }
                }
                if (groups.none { it.kind == BackupKind.BIOS } && ready.bios.isNotEmpty()) {
                    Detail("BIOS, keys and firmware: every file Loadout found is already on ${if (target.removable) "the card" else "this handheld"}.")
                }
                if (ready.plan.nothing.isNotEmpty()) Detail("Nothing found for: ${names(ready.plan.nothing)}")
                if (ready.plan.locked.isNotEmpty()) Detail("Closed by Android, needs wireless debugging: ${names(ready.plan.locked)}")
                for (note in ready.plan.notes) Detail(note)
                SetupRows(saveRows, working == null, null)
            }
            if (tab == 1 && ready != null) {
                if (ready.backups.isEmpty() && ready.zips.isEmpty()) {
                    Label("No backups found on this handheld or its card.", size = 14.sp, color = Palette.Muted, modifier = Modifier.padding(12.dp))
                    SetupRows(useRows, working == null, firstFocus)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Palette.Surface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        fun where(path: String): BackupPlace? = ready.places.firstOrNull { path.startsWith(it.root.path + "/") }
                        fun whereText(place: BackupPlace?): String = if (place?.removable == true) "on the card" else "on this handheld"
                        fun toText(place: BackupPlace): String = if (place.removable) "the card" else "this handheld"
                        ready.backups.forEachIndexed { index, backup ->
                            val key = backup.dir.path
                            val here = where(key)
                            SetupRow(
                                name = "${backup.manifest.device} · ${backup.manifest.savedOn}",
                                value = listOf(
                                    sizeText(backup.manifest.entries.sumOf { it.bytes }),
                                    plural(backup.manifest.entries.sumOf { it.files }, "file", "files"),
                                    whereText(here),
                                ).joinToString(" · "),
                                onClick = {
                                    if (working == null) {
                                        if (actions == null) onRestore(backup) else managing = if (managing == key) null else key
                                        confirming = null
                                    }
                                },
                                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                            if (actions != null && managing == key) {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Chip(text = "See and restore", on = false, onClick = { if (working == null) onRestore(backup) })
                                    for (other in ready.places.filter { it.root.path != here?.root?.path }) {
                                        Chip(text = "Copy to ${toText(other)}", on = false, onClick = { if (working == null) actions.onCopy(backup, other) })
                                    }
                                    Chip(text = "Export and send", on = false, onClick = { if (working == null) actions.onExport(backup) })
                                    // Deleting takes two presses, and says so.
                                    Chip(
                                        text = if (confirming == key) "Press again to delete" else "Delete",
                                        on = confirming == key,
                                        onClick = {
                                            if (working == null) {
                                                if (confirming == key) {
                                                    confirming = null
                                                    managing = null
                                                    actions.onDelete(backup)
                                                } else {
                                                    confirming = key
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                            Detail(backup.dir.path, maxLines = 1)
                        }
                        ready.zips.forEachIndexed { index, zip ->
                            val key = zip.file.path
                            SetupRow(
                                name = "Zip file · ${zip.manifest.device} · ${zip.manifest.savedOn}",
                                value = listOf(
                                    "${sizeText(zip.bytes)} unpacked",
                                    plural(zip.files, "file", "files"),
                                    whereText(where(key)),
                                ).joinToString(" · "),
                                onClick = {
                                    if (working == null && actions != null) {
                                        managing = if (managing == key) null else key
                                        confirming = null
                                    }
                                },
                                modifier = if (index == 0 && ready.backups.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                            )
                            if (actions != null && managing == key) {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    for (place in ready.places) {
                                        Chip(text = "Unpack to ${toText(place)}", on = false, onClick = { if (working == null) actions.onUnpack(zip, place) })
                                    }
                                    Chip(text = "Send", on = false, onClick = { if (working == null) actions.onSend(zip) })
                                    Chip(
                                        text = if (confirming == key) "Press again to delete" else "Delete",
                                        on = confirming == key,
                                        onClick = {
                                            if (working == null) {
                                                if (confirming == key) {
                                                    confirming = null
                                                    managing = null
                                                    actions.onDeleteZip(zip)
                                                } else {
                                                    confirming = key
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                            Detail(zip.file.path, maxLines = 1)
                        }
                    }
                    SetupRows(useRows, working == null, null)
                }
            }
        }
        BottomBar {
            if (tab == 0) {
                KeyHint("A", "Tick")
                KeyHint("X", "Emulators")
            } else {
                KeyHint("A", "Open or close")
            }
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (working == null) {
                if (needsLink) ActionButton(text = "Wireless debugging", onClick = onSetUpLink, primary = files == 0)
                if (tab == 0 && files > 0) ActionButton(text = "Back up ${sizeText(bytes)}", onClick = onBackUp, primary = true)
                ActionButton(
                    text = "Back",
                    onClick = onBack,
                    modifier = if (nothingToFocus) Modifier.focusRequester(firstFocus) else Modifier,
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
                    mark = if (replace) RowMark.ON else RowMark.OFF,
                )
                Detail(
                    if (replace) {
                        "${plural(differing, "file", "files")} will be replaced. This device's copy of each is kept beside it, ending in .loadout-backup."
                    } else {
                        "${plural(differing, "file", "files")}, such as settings an emulator made when it first opened. They stay as they are."
                    },
                    start = MarkedStart,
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
                    mark = when (row.status) {
                        RestoreStatus.READY -> if (included) RowMark.ON else RowMark.OFF
                        RestoreStatus.IN_PLACE -> RowMark.DONE
                        else -> RowMark.NONE
                    },
                )
                if (row.status == RestoreStatus.READY && included) {
                    for (folder in row.folders.distinct().take(2)) Detail("to $folder", maxLines = 1, start = MarkedStart)
                }
            }
        }
        BottomBar {
            KeyHint("A", "Toggle")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (working == null) {
                if (needsLink) ActionButton(text = "Wireless debugging", onClick = onSetUpLink, primary = count == 0)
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
