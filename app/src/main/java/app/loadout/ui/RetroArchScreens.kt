package app.loadout.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
    side: (@Composable (PickRow) -> Unit)? = null,
    sideWidth: Dp = 190.dp,
) {
    // The setting whose values are showing.
    var open by remember(title) { mutableStateOf<String?>(null) }
    // The value the D-pad is resting on, as its setting and the value: the panel shows it before it is chosen.
    var resting by remember(title) { mutableStateOf<Pair<String, String>?>(null) }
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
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
                    modifier = (if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) resting = null },
                    mark = if (row.changed) RowMark.ON else RowMark.NONE,
                )
                // The note sits above the choices, so it is read before one is picked and never scrolled off.
                if (row.note.isNotEmpty() && (open == row.key || index == 0)) {
                    Label(
                        row.note,
                        size = 12.sp,
                        color = Palette.Muted,
                        maxLines = 3,
                        modifier = Modifier.padding(start = 42.dp, end = 10.dp, bottom = 6.dp),
                    )
                }
                if (open == row.key) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 42.dp, end = 8.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (choice in row.choices) {
                            Chip(
                                text = choice.title,
                                on = choice.value == row.value,
                                onClick = { onPick(row.key, choice.value) },
                                onFocus = { resting = row.key to choice.value },
                            )
                        }
                    }
                }
            }
        }
        // The panel shows the row that is open, or the first one until a row is opened.
        val shown = rows.firstOrNull { it.key == open } ?: rows.firstOrNull()
        if (side != null && shown != null) {
            Column(
                modifier = Modifier
                    .width(sideWidth)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // While the D-pad rests on a value of this row, the panel shows that value.
                val looking = resting?.takeIf { it.first == shown.key }?.second
                side(if (looking == null) shown else PickRow(shown.key, shown.title, shown.choices, shown.current, looking, shown.note))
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

// ---------------------------------------------------------------- Shader illustration

private const val SCENE_COLUMNS = 40
private const val SCENE_ROWS = 30

/** A small made-up scene, one colour per pixel: sky, sun, two mountains, grass, a house and a tree. */
private fun sceneColour(x: Int, y: Int): Color {
    val inHouse = x in 6..12 && y in 16..21
    val inRoof = y in 13..15 && kotlin.math.abs(x - 9) <= (y - 12) + 1
    val inLeaves = (x - 30) * (x - 30) + (y - 14) * (y - 14) <= 9
    return when {
        inHouse && x == 9 && y >= 19 -> Color(0xFF3B2A20)
        inHouse && y == 17 && (x == 7 || x == 11) -> Color(0xFFFFE9A8)
        inHouse -> Color(0xFFD9534F)
        inRoof -> Color(0xFF7A2E2B)
        inLeaves -> Color(0xFF1F7A3A)
        x == 30 && y in 17..21 -> Color(0xFF6B4226)
        y >= 24 -> Color(0xFF2E7D3A)
        y >= 18 -> Color(0xFF3FA34D)
        (x - 31) * (x - 31) + (y - 6) * (y - 6) <= 9 && y < 10 && x > 27 -> Color(0xFFFFD54A)
        y in 8..17 && kotlin.math.abs(x - 14) <= (y - 8) -> if (y <= 10) Color(0xFFE8EEF7) else Color(0xFF5E6B8A)
        y in 11..17 && kotlin.math.abs(x - 23) <= (y - 11) -> Color(0xFF47557A)
        y < 6 -> Color(0xFF2B4C9B)
        y < 12 -> Color(0xFF4F7FD1)
        else -> Color(0xFF86B7F0)
    }
}

private val greenScreen = listOf(Color(0xFF0F380F), Color(0xFF306230), Color(0xFF8BAC0F), Color(0xFF9BBC0F))
private val greyScreen = listOf(Color(0xFF1C1C1C), Color(0xFF5A5A5A), Color(0xFFA5A5A5), Color(0xFFC8C8B4))

/** The nearest of four shades, as a screen with four shades would show the colour. */
private fun fourShades(colour: Color, shades: List<Color>): Color {
    val light = 0.299f * colour.red + 0.587f * colour.green + 0.114f * colour.blue
    return shades[(light * 4).toInt().coerceIn(0, 3)]
}

/**
 * A drawing of what a kind of shader does to a picture. look is one of crt, crt-curved, lcd,
 * dmg, pocket, scanlines or sharp; anything else shows the picture as it is. It is Loadout's
 * own illustration, not the shader itself.
 */
@Composable
fun ShaderPreview(look: String, modifier: Modifier = Modifier) {
    val tube = look == "crt" || look == "crt-curved"
    val grid = look == "lcd" || look == "dmg" || look == "pocket"
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(SCENE_COLUMNS.toFloat() / SCENE_ROWS)
            .clip(RoundedCornerShape(if (look == "crt-curved") 22.dp else 6.dp))
            .background(Color.Black),
    ) {
        val w = size.width / SCENE_COLUMNS
        val h = size.height / SCENE_ROWS
        for (y in 0 until SCENE_ROWS) {
            for (x in 0 until SCENE_COLUMNS) {
                val colour = sceneColour(x, y).let {
                    when (look) {
                        "dmg" -> fourShades(it, greenScreen)
                        "pocket" -> fourShades(it, greyScreen)
                        else -> it
                    }
                }
                // Each square overlaps the next a little, so no gaps show between them.
                drawRect(colour, Offset(x * w, y * h), Size(w + 0.6f, h + 0.6f))
            }
        }
        if (tube || look == "scanlines") {
            val dark = Color.Black.copy(alpha = if (tube) 0.36f else 0.46f)
            for (y in 0 until SCENE_ROWS) drawRect(dark, Offset(0f, y * h + h * 0.6f), Size(size.width, h * 0.4f))
        }
        if (tube) {
            val grille = Color.Black.copy(alpha = 0.18f)
            for (x in 0 until SCENE_COLUMNS) drawRect(grille, Offset(x * w + w * 0.78f, 0f), Size(w * 0.22f, size.height))
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = if (look == "crt-curved") 0.6f else 0.4f)),
                    center = Offset(size.width / 2, size.height / 2),
                    radius = size.width * 0.72f,
                ),
            )
        }
        if (grid) {
            val line = Color.Black.copy(alpha = if (look == "lcd") 0.3f else 0.22f)
            for (x in 0 until SCENE_COLUMNS) drawRect(line, Offset(x * w, 0f), Size(w * 0.16f, size.height))
            for (y in 0 until SCENE_ROWS) drawRect(line, Offset(0f, y * h), Size(size.width, h * 0.16f))
        }
    }
}

/** Where a shader's bundled picture is kept in the app, by the shader's id. */
fun shaderPicture(id: String): String = "shaders/$id.webp"

/**
 * A picture bundled with the app. dotForDot shows it at its own size whenever the panel is
 * wide enough, because stretching would smear the fine lines a shader draws; otherwise it is
 * fitted to the panel's width. Returns false when there is no such picture.
 */
@Composable
private fun BundledPicture(path: String, dotForDot: Boolean): Boolean {
    val context = LocalContext.current
    val picture = remember(path) {
        runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
    } ?: return false
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val room = with(density) { maxWidth.toPx() }
        if (dotForDot && room >= picture.width) {
            Image(
                bitmap = picture,
                contentDescription = null,
                filterQuality = FilterQuality.None,
                modifier = Modifier.requiredSize(
                    with(density) { picture.width.toDp() },
                    with(density) { picture.height.toDp() },
                ),
            )
        } else {
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().aspectRatio(picture.width.toFloat() / picture.height),
            )
        }
    }
    return true
}

/**
 * The panel beside the shader list: the shader's picture, its name and a line about it. A
 * shader with no bundled picture falls back to Loadout's drawing of the style, and a row that
 * is not a shader at all (look is null) shows only its words.
 */
@Composable
fun ShaderSide(picture: String?, look: String?, title: String, note: String) {
    val real = picture != null && BundledPicture(picture, dotForDot = true)
    if (!real && look != null) ShaderPreview(look)
    Label(title, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1)
    if (note.isNotEmpty()) Label(note, size = 12.sp, color = Palette.Muted, maxLines = 6)
    val caption = when {
        real -> "The real shader on Loadout's test picture, zoomed in."
        picture != null -> "A drawing of the style, not the shader itself."
        else -> ""
    }
    if (caption.isNotEmpty()) Label(caption, size = 11.sp, color = Palette.Muted, maxLines = 2)
}

/** Where a picture of RetroArch's menu is kept in the app, by its name. */
fun menuPicture(name: String): String = "menus/$name.webp"

/** Where an overlay's picture is kept in the app, by the overlay's id. */
fun overlayPicture(id: String): String = "overlays/$id.webp"

/**
 * The panel beside a list whose choices have a whole-screen picture: the picture, the name
 * of what is chosen, a line about it, and caption saying what the picture is. missing is
 * said instead when there is no picture; leave it empty to say nothing.
 */
@Composable
fun MenuSide(
    picture: String?,
    title: String,
    note: String = "",
    caption: String = "RetroArch's own menu, captured on a computer. Yours will have the same look with your own entries.",
    missing: String = "No picture for this one.",
) {
    val shown = picture != null && BundledPicture(picture, dotForDot = false)
    Label(title, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 2)
    if (note.isNotEmpty()) Label(note, size = 12.sp, color = Palette.Muted, maxLines = 5)
    val last = if (shown) caption else missing
    if (last.isNotEmpty()) Label(last, size = 11.sp, color = Palette.Muted, maxLines = 3)
}
