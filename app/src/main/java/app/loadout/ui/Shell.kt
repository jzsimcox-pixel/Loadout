package app.loadout.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.loadout.R
import app.loadout.storage.WalkStep

/** The parts of the app the sidebar opens. */
enum class Section(val title: String) {
    DEVICE("Device"),
    SYSTEMS("Systems"),
    SETUP("Your setup"),
    APPS("Apps"),
    ESDE("ES-DE"),
    BIOS("BIOS files"),
    SETTINGS("Settings"),
    BACKUP("Back up"),
    DRIVERS("Drivers"),
    UPDATES("Updates"),
    RETROARCH("RetroArch"),
}

/** Loadout's mark, the same drawing as the app icon, on a small tile. */
@Composable
fun Logo(size: Dp = 36.dp) {
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(Palette.Bg)
            .border(1.dp, Palette.Raised, shape),
        contentAlignment = Alignment.Center,
    ) {
        // The icon's drawing leaves a wide margin for launchers to crop, so it is shown enlarged.
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "Loadout",
            modifier = Modifier.requiredSize(size * 1.7f),
            colorFilter = ColorFilter.tint(Palette.Accent),
        )
    }
}

/** A plain line icon for each section. */
@Composable
private fun SectionIcon(section: Section, color: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val w = s * 0.1f
        val line = Stroke(width = w, cap = StrokeCap.Round)
        fun box(x: Float, y: Float, width: Float, height: Float, r: Float = 0.08f) = drawRoundRect(
            color = color,
            topLeft = Offset(s * x, s * y),
            size = Size(s * width, s * height),
            cornerRadius = CornerRadius(s * r, s * r),
            style = line,
        )
        fun stroke(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(s * x1, s * y1), Offset(s * x2, s * y2), w, StrokeCap.Round)
        fun dot(x: Float, y: Float, r: Float = 0.07f) = drawCircle(color, s * r, Offset(s * x, s * y))
        when (section) {
            Section.DEVICE -> {
                box(0.06f, 0.28f, 0.88f, 0.44f, 0.14f)
                box(0.34f, 0.38f, 0.32f, 0.24f, 0.04f)
            }
            Section.SYSTEMS -> {
                box(0.10f, 0.10f, 0.32f, 0.32f)
                box(0.58f, 0.10f, 0.32f, 0.32f)
                box(0.10f, 0.58f, 0.32f, 0.32f)
                box(0.58f, 0.58f, 0.32f, 0.32f)
            }
            Section.SETUP -> {
                for (y in listOf(0.22f, 0.50f, 0.78f)) {
                    dot(0.14f, y)
                    stroke(0.36f, y, 0.90f, y)
                }
            }
            Section.APPS -> {
                // A tile with a play mark.
                box(0.10f, 0.10f, 0.80f, 0.80f, 0.16f)
                stroke(0.40f, 0.32f, 0.68f, 0.50f)
                stroke(0.68f, 0.50f, 0.40f, 0.68f)
                stroke(0.40f, 0.68f, 0.40f, 0.32f)
            }
            Section.ESDE -> {
                box(0.08f, 0.14f, 0.84f, 0.54f)
                stroke(0.50f, 0.68f, 0.50f, 0.88f)
                stroke(0.32f, 0.88f, 0.68f, 0.88f)
            }
            Section.BIOS -> {
                box(0.24f, 0.24f, 0.52f, 0.52f)
                for (p in listOf(0.38f, 0.62f)) {
                    stroke(p, 0.06f, p, 0.24f)
                    stroke(p, 0.76f, p, 0.94f)
                    stroke(0.06f, p, 0.24f, p)
                    stroke(0.76f, p, 0.94f, p)
                }
            }
            Section.SETTINGS -> {
                val knobs = listOf(0.22f to 0.66f, 0.50f to 0.34f, 0.78f to 0.58f)
                for ((y, x) in knobs) {
                    stroke(0.10f, y, 0.90f, y)
                    dot(x, y, 0.10f)
                }
            }
            Section.BACKUP -> {
                box(0.12f, 0.12f, 0.76f, 0.76f)
                box(0.30f, 0.12f, 0.36f, 0.24f, 0.03f)
                box(0.30f, 0.56f, 0.40f, 0.32f, 0.03f)
            }
            Section.DRIVERS -> {
                stroke(0.50f, 0.12f, 0.90f, 0.34f)
                stroke(0.90f, 0.34f, 0.50f, 0.56f)
                stroke(0.50f, 0.56f, 0.10f, 0.34f)
                stroke(0.10f, 0.34f, 0.50f, 0.12f)
                stroke(0.10f, 0.60f, 0.50f, 0.84f)
                stroke(0.50f, 0.84f, 0.90f, 0.60f)
            }
            Section.UPDATES -> {
                drawArc(
                    color = color,
                    startAngle = -20f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(s * 0.14f, s * 0.14f),
                    size = Size(s * 0.72f, s * 0.72f),
                    style = line,
                )
                stroke(0.86f, 0.12f, 0.86f, 0.40f)
                stroke(0.86f, 0.40f, 0.58f, 0.40f)
            }
            Section.RETROARCH -> {
                // A D-pad.
                box(0.36f, 0.08f, 0.28f, 0.84f, 0.06f)
                box(0.08f, 0.36f, 0.84f, 0.28f, 0.06f)
            }
        }
    }
}

@Composable
private fun NavItem(section: Section, selected: Boolean, count: Int, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val ink = if (selected) Palette.OnAccent else Palette.Soft
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (selected) Palette.Accent else Color.Transparent)
            .border(2.dp, if (focused) Palette.Text else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionIcon(section, ink)
        Label(section.title, size = 14.sp, color = ink, weight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        if (count > 0) {
            Spacer(Modifier.weight(1f))
            // How many things are waiting in this section.
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) Palette.OnAccent else Palette.Accent)
                    .padding(horizontal = 7.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(count.toString(), size = 12.sp, color = if (selected) Palette.Accent else Palette.OnAccent, weight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/**
 * The walkthrough's place in the sidebar. reached: the furthest step got to, which with the
 * ones before it can be gone back to. onLeave returns to the app's own sections.
 */
class WalkRail(val current: WalkStep, val reached: WalkStep, val onOpen: (WalkStep) -> Unit, val onLeave: () -> Unit)

@Composable
private fun StepItem(step: WalkStep, current: Boolean, done: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val ink = if (current) Palette.OnAccent else if (done) Palette.Soft else Palette.Muted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (current) Palette.Accent else Color.Transparent)
            .border(2.dp, if (focused) Palette.Text else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (current) Palette.OnAccent else if (done) Palette.SurfaceOn else Color.Transparent)
                .border(1.dp, if (current || done) Color.Transparent else Palette.BorderStrong, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                CheckMark(color = Palette.Accent, size = 13.dp)
            } else {
                Label(step.number.toString(), size = 12.sp, color = if (current) Palette.Accent else Palette.Muted, weight = FontWeight.Bold, maxLines = 1)
            }
        }
        Label(step.title, size = 14.sp, color = ink, weight = if (current) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

/**
 * The frame every screen sits in: a sidebar listing the app's sections, with the current
 * one marked, and the screen itself beside it. counts: a number to show beside a section.
 * link: how wireless debugging stands, shown under the device's name.
 */
@Composable
fun Shell(
    device: String,
    current: Section,
    onOpen: (Section) -> Unit,
    counts: Map<Section, Int> = emptyMap(),
    walk: WalkRail? = null,
    link: LinkState = LinkState.NONE,
    content: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg),
    ) {
        Column(
            modifier = Modifier
                .width(184.dp)
                .fillMaxHeight()
                .background(Palette.Side)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Logo(34.dp)
                Column {
                    Label("Loadout", size = 16.sp, weight = FontWeight.Bold, maxLines = 1)
                    Label(device, size = 11.sp, color = Palette.Muted, maxLines = 1)
                    // Whether wireless debugging is connected right now, so it is never open unnoticed.
                    when (link) {
                        LinkState.CONNECTED -> Label("● Debugging connected", size = 10.sp, color = Palette.Accent, weight = FontWeight.SemiBold, maxLines = 1)
                        LinkState.PAIRED -> Label("○ Debugging paired, off", size = 10.sp, color = Palette.Muted, maxLines = 1)
                        LinkState.NONE -> {}
                    }
                }
            }
            if (walk == null) {
                for (section in Section.entries) {
                    NavItem(section, selected = section == current, count = counts[section] ?: 0, onClick = { onOpen(section) })
                }
            } else {
                // During the walkthrough the sections give way to its steps, in order.
                for (step in WalkStep.entries) {
                    StepItem(
                        step = step,
                        current = step == walk.current,
                        done = step.ordinal < walk.reached.ordinal && step != walk.current,
                        onClick = { if (step.ordinal <= walk.reached.ordinal) walk.onOpen(step) },
                    )
                }
                Spacer(Modifier.height(10.dp))
                ActionButton(
                    text = if (walk.current == WalkStep.FINISH) "All of Loadout" else "Leave walkthrough",
                    onClick = walk.onLeave,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(Palette.Border),
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            content()
        }
    }
}
