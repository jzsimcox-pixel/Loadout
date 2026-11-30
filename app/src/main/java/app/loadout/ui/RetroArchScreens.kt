package app.loadout.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import app.loadout.install.RetroArchView
import app.loadout.storage.PickRow

/**
 * A list of RetroArch settings, each opening into the values it can take. Used for the
 * hotkeys and for the menu's look. changes: how many settings applying would write.
 * extra: one more button for the bottom bar, as its label and what it does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PickerScreen(
    title: String,
    intro: String,
    view: RetroArchView,
    rows: List<PickRow>,
    changes: Int,
    message: String?,
    extra: Pair<String, () -> Unit>?,
    onPick: (String, String) -> Unit,
    onApply: () -> Unit,
    onSetUpLink: () -> Unit,
    onBack: () -> Unit,
) {
    // The setting whose values are showing.
    var open by remember(title) { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(view, title) { requestFocusSafely(firstFocus) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TopBar(title, if (view is RetroArchView.Ready) "$changes to change" else "")
        Label(
            text = message ?: when (view) {
                RetroArchView.Loading -> "Reading RetroArch's settings…"
                RetroArchView.NotInstalled -> "RetroArch isn't installed. Install it from a system's page, then come back."
                RetroArchView.NoFile -> "RetroArch hasn't saved its settings yet. Open it once, close it, then come back."
                RetroArchView.Locked -> "Android keeps RetroArch's folder closed on this device. Set up wireless debugging to reach it."
                is RetroArchView.Ready -> (if (view.linked) "Wireless debugging is connected. " else "") + intro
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
                val now = row.titleOf(row.value)
                SetupRow(
                    name = row.title,
                    value = if (row.changed) "$now · was ${row.titleOf(row.current)}" else now,
                    onClick = { open = if (open == row.key) null else row.key },
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    mark = if (row.changed) RowMark.ON else RowMark.NONE,
                )
                if (open == row.key) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 42.dp, end = 8.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (choice in row.choices) {
                            Chip(text = choice.title, on = choice.value == row.value, onClick = { onPick(row.key, choice.value) })
                        }
                    }
                }
                if (row.note.isNotEmpty() && (open == row.key || index == 0)) {
                    Label(
                        row.note,
                        size = 12.sp,
                        color = Palette.Muted,
                        maxLines = 2,
                        modifier = Modifier.padding(start = 42.dp, end = 10.dp, bottom = 4.dp),
                    )
                }
            }
        }
        BottomBar {
            KeyHint("A", "Choose")
            KeyHint("B", "Back")
            Spacer(Modifier.weight(1f))
            if (view == RetroArchView.Locked) ActionButton(text = "Wireless debugging", onClick = onSetUpLink, primary = true)
            if (extra != null) ActionButton(text = extra.first, onClick = extra.second)
            if (changes > 0) ActionButton(text = "Apply $changes", onClick = onApply, primary = true)
            ActionButton(
                text = "Back",
                onClick = onBack,
                modifier = if (rows.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}
