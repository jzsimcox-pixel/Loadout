package app.loadout.storage

/** One value a setting can take, with the name shown for it. alias: another spelling RetroArch accepts. */
class Choice(val value: String, val title: String, val alias: String = "")

/**
 * One setting the user picks a value for. current is what RetroArch has now and picked is
 * what the user chose here, if anything. note is a line of help shown under the row.
 */
class PickRow(
    val key: String,
    val title: String,
    val choices: List<Choice>,
    val current: String,
    val picked: String? = null,
    val note: String = "",
) {
    val value: String get() = picked ?: current
    val changed: Boolean get() = picked != null && picked != current

    fun titleOf(value: String): String = choices.firstOrNull { it.value == value }?.title ?: value
}

/** Reads and writes the handful of retroarch.cfg lines Loadout offers. No Android code here. */
object RetroArchCfg {
    private val entry = Regex("^\\s*([A-Za-z0-9_.-]+)\\s*=\\s*\"?([^\"]*)\"?\\s*$")

    /** Every setting in the file, by name. A name written twice keeps its first value, as RetroArch does. */
    fun read(text: String): Map<String, String> {
        val values = LinkedHashMap<String, String>()
        for (line in text.lineSequence()) {
            if (line.trimStart().startsWith("#")) continue
            val match = entry.find(line.removeSuffix("\r")) ?: continue
            values.putIfAbsent(match.groupValues[1], match.groupValues[2].trim())
        }
        return values
    }

    /** The lines that set these values, in the form RetroArch writes them. */
    fun patch(values: Map<String, String>): String = values.entries.joinToString("\n") { (key, value) -> "$key = \"$value\"" }
}

/** RetroArch's hotkeys: the things it can do at a button press, and the buttons of a handheld. */
object RetroArchHotkeys {
    const val ENABLE = "input_enable_hotkey_btn"
    const val MENU = "input_menu_toggle_btn"
    const val NONE = "nul"

    /** Each action's name in retroarch.cfg, what it is called here, and a note where one helps. */
    val actions: List<Triple<String, String, String>> = listOf(
        Triple(ENABLE, "Hotkey button", "Hold this one, then press any of the buttons below."),
        Triple(MENU, "Open RetroArch's menu", ""),
        Triple("input_exit_emulator_btn", "Quit the game", ""),
        Triple("input_save_state_btn", "Save state", ""),
        Triple("input_load_state_btn", "Load state", ""),
        Triple("input_state_slot_increase_btn", "Next save slot", ""),
        Triple("input_state_slot_decrease_btn", "Previous save slot", ""),
        Triple("input_hold_fast_forward_btn", "Fast forward while held", ""),
        Triple("input_toggle_fast_forward_btn", "Fast forward on and off", ""),
        Triple("input_rewind_btn", "Rewind while held", "Rewind also has to be switched on inside RetroArch."),
        Triple("input_pause_toggle_btn", "Pause", ""),
        Triple("input_reset_btn", "Reset the game", ""),
        Triple("input_screenshot_btn", "Take a screenshot", ""),
        Triple("input_fps_toggle_btn", "Show or hide the frame rate", ""),
        Triple("input_audio_mute_btn", "Mute", ""),
        Triple("input_shader_next_btn", "Next shader", ""),
    )

    /** A handheld's buttons, by the number Android gives each one. The D-pad is written as a hat. */
    val buttons: List<Choice> = listOf(
        Choice(NONE, "None"),
        Choice("109", "Select"),
        Choice("108", "Start"),
        Choice("102", "L1"),
        Choice("103", "R1"),
        Choice("104", "L2"),
        Choice("105", "R2"),
        Choice("106", "Left stick click"),
        Choice("107", "Right stick click"),
        Choice("96", "A"),
        Choice("97", "B"),
        Choice("99", "X"),
        Choice("100", "Y"),
        Choice("h0up", "D-pad up"),
        Choice("h0down", "D-pad down"),
        Choice("h0left", "D-pad left"),
        Choice("h0right", "D-pad right"),
    )

    /** Loadout's own set: hold Select, then Start quits, R1 saves, L1 loads, R2 fast forwards, Y opens the menu, X shows the frame rate. */
    val defaults: Map<String, String> = linkedMapOf(
        ENABLE to "109",
        MENU to "100",
        "input_exit_emulator_btn" to "108",
        "input_save_state_btn" to "103",
        "input_load_state_btn" to "102",
        "input_hold_fast_forward_btn" to "105",
        "input_fps_toggle_btn" to "99",
    )

    /**
     * Settings that go with a hotkey button once the menu has a hotkey of its own: the built-in
     * button combinations are switched off so they cannot fire by accident, and quitting takes
     * two presses.
     */
    private val companions = mapOf(
        "input_menu_toggle_gamepad_combo" to "0",
        "input_quit_gamepad_combo" to "0",
        "quit_press_twice" to "true",
    )

    private fun normal(value: String?): String = value?.takeIf { it.isNotBlank() } ?: NONE

    /** One row per action, showing what the file has and what was picked here. */
    fun rows(values: Map<String, String>, picks: Map<String, String>): List<PickRow> =
        actions.map { (key, title, note) ->
            val current = normal(values[key])
            // A button Loadout has no name for is still offered, so it can be kept.
            val choices = if (buttons.any { it.value == current }) buttons else buttons + Choice(current, "Button $current")
            val sharedWith = normal(picks[key] ?: values[key]).takeIf { it != NONE }?.let { mine ->
                actions.firstOrNull { (other, _, _) -> other != key && other != ENABLE && key != ENABLE && normal(picks[other] ?: values[other]) == mine }?.second
            }
            PickRow(key, title, choices, current, picks[key], listOfNotNull(note.ifEmpty { null }, sharedWith?.let { "Same button as \"$it\"." }).joinToString(" "))
        }

    /** What applying the picks would write. Picks that match the file are left out. */
    fun changes(values: Map<String, String>, picks: Map<String, String>): Map<String, String> {
        val changed = LinkedHashMap<String, String>()
        for ((key, value) in picks) if (normal(values[key]) != value) changed[key] = value
        if (changed.isEmpty()) return changed
        val enable = normal(picks[ENABLE] ?: values[ENABLE])
        val menu = normal(picks[MENU] ?: values[MENU])
        if (enable != NONE && menu != NONE) {
            for ((key, value) in companions) if (values[key] != value) changed[key] = value
        }
        return changed
    }
}

/** How RetroArch's own menu looks: its style, and the colours and icons of the styles that have them. */
object RetroArchLook {
    const val DRIVER = "menu_driver"

    private val drivers = listOf(
        Choice("xmb", "XMB"),
        Choice("ozone", "Ozone"),
        Choice("rgui", "RGUI"),
        Choice("glui", "Material UI"),
    )

    private fun numbered(vararg titles: String) = titles.mapIndexed { index, title -> Choice(index.toString(), title) }

    private val xmbColours = numbered(
        "Legacy Red", "Dark Purple", "Midnight Blue", "Golden", "Electric Blue", "Apple Green", "Undersea",
        "Volcanic Red", "Dark", "Light", "Wallpaper", "Morning Blue", "Sunbeam", "Lime", "Pikachu Yellow",
        "GameCube Purple", "Famicom Red", "Flaming Hot", "Ice Cold", "Midgar", "Gray Dark", "Gray Light",
    )

    private val xmbIcons = numbered(
        "Monochrome", "FlatUI", "FlatUX", "Pixel", "Systematic", "Dot-Art", "Custom", "Retrosystem",
        "Monochrome Inverted", "Automatic", "Automatic Inverted", "Daite",
    )

    /** Newer RetroArch writes Ozone's colour by name and older by number; it reads either. */
    private val ozoneColours = listOf(
        "basic_white" to "Basic White", "basic_black" to "Basic Black", "nord" to "Nord", "gruvbox_dark" to "Gruvbox Dark",
        "boysenberry" to "Boysenberry", "hacking_the_kernel" to "Hacking the Kernel", "twilight_zone" to "Twilight Zone",
        "dracula" to "Dracula", "solarized_dark" to "Solarized Dark", "solarized_light" to "Solarized Light",
        "gray_dark" to "Gray Dark", "gray_light" to "Gray Light", "purple_rain" to "Purple Rain", "selenium" to "Selenium",
        "evergarden" to "Evergarden",
    ).mapIndexed { index, (id, title) -> Choice(index.toString(), title, alias = id) }

    /** setting name, title, the menu style it belongs to, its values, what it starts as, a note. */
    private class Setting(val key: String, val title: String, val driver: String, val choices: List<Choice>, val fallback: String, val note: String = "")

    private val settings = listOf(
        Setting("xmb_menu_color_theme", "XMB colour", "xmb", xmbColours, "4"),
        Setting(
            "xmb_theme", "XMB icons", "xmb", xmbIcons, "0",
            "Icon sets come with RetroArch's assets: Main Menu, Online Updater, Update Assets.",
        ),
        Setting("ozone_menu_color_theme", "Ozone colour", "ozone", ozoneColours, "1"),
    )

    /**
     * The name of the bundled picture of RetroArch's menu with this row's value, or null when
     * there is none. rows: the rows on screen with it, so the style can follow its colour. They are RetroArch's own menus, captured by tools/menu_pictures.py.
     */
    fun picture(row: PickRow, rows: List<PickRow> = emptyList()): String? {
        if (row.key == DRIVER) {
            // The style is shown in the colour it has now, when there is a picture of that.
            val colourOf = mapOf("xmb" to "xmb_menu_color_theme", "ozone" to "ozone_menu_color_theme")
            val colour = rows.firstOrNull { it.key == colourOf[row.value] }
            colour?.let { picture(it) }?.let { return it }
        }
        return when (row.key) {
            DRIVER -> "menu-${row.value}"
            "xmb_menu_color_theme" -> "xmb-colour-${row.value}"
            "xmb_theme" -> "xmb-icons-${row.value}"
            "ozone_menu_color_theme" -> "ozone-colour-${row.value}"
            else -> null
        }?.takeIf { it in pictures() }
    }

    /**
     * The values that have no picture. XMB's Wallpaper colour and Custom icons show files of
     * the user's own. The rest are newer than the RetroArch the pictures were captured with:
     * XMB's two greys, the FlatUX icons and Ozone's last two colours.
     */
    private val noPicture = setOf(
        "xmb-colour-10", "xmb-colour-20", "xmb-colour-21", "xmb-icons-2", "xmb-icons-6", "ozone-colour-13", "ozone-colour-14",
    )

    /** Every picture the rows can ask for, so a test can check each one is bundled. */
    fun pictures(): List<String> = (
        drivers.map { "menu-${it.value}" } +
            xmbColours.map { "xmb-colour-${it.value}" } + xmbIcons.map { "xmb-icons-${it.value}" } +
            ozoneColours.map { "ozone-colour-${it.value}" }
        ).filterNot { it in noPicture }

    /** The value as one of the choices, whichever spelling the file used. */
    private fun normal(setting: Setting, value: String?): String {
        val text = value?.takeIf { it.isNotBlank() } ?: return setting.fallback
        return setting.choices.firstOrNull { it.value == text || it.alias == text }?.value ?: text
    }

    /** The menu style row, then the rows of whichever style is chosen. */
    fun rows(values: Map<String, String>, picks: Map<String, String>): List<PickRow> {
        val driverNow = values[DRIVER]?.takeIf { it.isNotBlank() } ?: "ozone"
        val driverChoices = if (drivers.any { it.value == driverNow }) drivers else drivers + Choice(driverNow, driverNow)
        val driver = picks[DRIVER] ?: driverNow
        val style = PickRow(DRIVER, "Menu style", driverChoices, driverNow, picks[DRIVER], "RetroArch has to be closed and opened again to change style.")
        return listOf(style) + settings.filter { it.driver == driver }.map { setting ->
            PickRow(setting.key, setting.title, setting.choices, normal(setting, values[setting.key]), picks[setting.key], setting.note)
        }
    }

    /** What applying the picks would write, in the spelling the file already uses. */
    fun changes(values: Map<String, String>, picks: Map<String, String>): Map<String, String> {
        val changed = LinkedHashMap<String, String>()
        picks[DRIVER]?.let { if (it != values[DRIVER]) changed[DRIVER] = it }
        for (setting in settings) {
            val picked = picks[setting.key] ?: continue
            if (picked == normal(setting, values[setting.key]) && values[setting.key] != null) continue
            val choice = setting.choices.firstOrNull { it.value == picked }
            // A file that names its value keeps names; one that numbers it, or has none yet, gets a number.
            val named = values[setting.key]?.let { it.isNotBlank() && it.toIntOrNull() == null } == true
            changed[setting.key] = if (named && choice != null && choice.alias.isNotEmpty()) choice.alias else picked
        }
        return changed
    }
}
