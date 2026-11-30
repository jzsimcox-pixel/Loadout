package app.loadout.ui

import androidx.compose.ui.graphics.Color

/** Navy surfaces with one lime accent, the same lime as the app icon. */
object Palette {
    val Bg = Color(0xFF0B1730)

    /** The sidebar, a step darker than the page. */
    val Side = Color(0xFF08122A)
    val Surface = Color(0xFF13294D)

    /** Something switched on: a dark green that sits beside the lime. */
    val SurfaceOn = Color(0xFF1D3A2C)

    /** The chosen option of a switch, lifted off its track. */
    val Raised = Color(0xFF2A4578)
    val IconBg = Color(0xFF1B325C)
    val Border = Color(0xFF1B2F57)
    val BorderStrong = Color(0xFF3A4B6E)

    /** The outline of an empty tick box. */
    val Box = Color(0xFF7C8FB3)
    val Text = Color(0xFFF2F5FA)
    val Muted = Color(0xFFA9B8D0)

    /** Text that is not the focus of the page, such as sidebar entries. */
    val Soft = Color(0xFFC9D4E6)
    val Accent = Color(0xFFB6F22A)
    val OnAccent = Color(0xFF0B1730)
    val Warn = Color(0xFFFFB066)
}
