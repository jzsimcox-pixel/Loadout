package app.loadout

import app.loadout.storage.CfgMerge
import app.loadout.storage.RetroArchCfg
import app.loadout.storage.RetroArchHotkeys
import app.loadout.storage.RetroArchLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetroArchTest {
    private val cfg = listOf(
        "# a comment = \"ignored\"",
        "input_enable_hotkey_btn = \"109\"",
        "input_save_state_btn = \"103\"",
        "input_load_state_btn = \"188\"",
        "video_driver = \"vulkan\"",
        "input_save_state_btn = \"1\"",
        "",
    ).joinToString("\n")
    private val values = RetroArchCfg.read(cfg)

    @Test
    fun everyMenuLookThatHasAPictureHasItBundled() {
        // The pictures are RetroArch's own menus, captured by tools/menu_pictures.py.
        val bundled = java.io.File("src/main/assets/menus").list()!!.toSet()
        assertEquals(RetroArchLook.pictures().map { "$it.webp" }.toSet(), bundled)

        val rows = RetroArchLook.rows(mapOf("menu_driver" to "xmb", "xmb_menu_color_theme" to "4"), mapOf("xmb_theme" to "6"))
        assertEquals("menu-xmb", RetroArchLook.picture(rows.first { it.key == "menu_driver" }))
        assertEquals("xmb-colour-4", RetroArchLook.picture(rows.first { it.key == "xmb_menu_color_theme" }))
        // The style row is shown in the colour the menu has, and plain when that has no picture.
        assertEquals("xmb-colour-4", RetroArchLook.picture(rows.first { it.key == "menu_driver" }, rows))
        val wallpaper = RetroArchLook.rows(mapOf("menu_driver" to "xmb", "xmb_menu_color_theme" to "10"), emptyMap())
        assertEquals("menu-xmb", RetroArchLook.picture(wallpaper.first(), wallpaper))
        // Looking at another style, before it is chosen, shows that style and not this one's colour.
        val peek = app.loadout.storage.PickRow("menu_driver", "Menu style", rows.first().choices, "xmb", "ozone")
        assertEquals("menu-ozone", RetroArchLook.picture(peek, rows))
        val rgui = RetroArchLook.rows(mapOf("menu_driver" to "rgui"), emptyMap())
        assertEquals("menu-rgui", RetroArchLook.picture(rgui.first(), rgui))
        // Custom icons are the user's own files, so there is nothing to show.
        assertEquals(null, RetroArchLook.picture(rows.first { it.key == "xmb_theme" }))
    }

    @Test
    fun theSettingsFileIsReadByName() {
        assertEquals("109", values["input_enable_hotkey_btn"])
        assertEquals("vulkan", values["video_driver"])
        // A name written twice keeps its first value.
        assertEquals("103", values["input_save_state_btn"])
        assertFalse(values.keys.any { it.contains("comment") })
    }

    @Test
    fun eachActionShowsItsButtonAndWhatWasPicked() {
        val rows = RetroArchHotkeys.rows(values, mapOf("input_exit_emulator_btn" to "108")).associateBy { it.key }
        val enable = rows.getValue(RetroArchHotkeys.ENABLE)
        assertEquals("Select", enable.titleOf(enable.value))
        assertFalse(enable.changed)
        val quit = rows.getValue("input_exit_emulator_btn")
        assertTrue(quit.changed)
        assertEquals("Start", quit.titleOf(quit.value))
        assertEquals("None", quit.titleOf(quit.current))
        // A button Loadout has no name for can still be kept.
        val load = rows.getValue("input_load_state_btn")
        assertEquals("Button 188", load.titleOf(load.value))
        assertTrue(load.choices.any { it.value == "188" })
        assertEquals(RetroArchHotkeys.actions.size, rows.size)
    }

    @Test
    fun twoActionsOnOneButtonAreFlagged() {
        val rows = RetroArchHotkeys.rows(values, mapOf("input_pause_toggle_btn" to "103")).associateBy { it.key }
        assertTrue(rows.getValue("input_pause_toggle_btn").note.contains("Save state"))
        assertTrue(rows.getValue("input_save_state_btn").note.contains("Pause"))
        assertFalse(rows.getValue("input_reset_btn").note.contains("Same button"))
    }

    @Test
    fun onlyRealChangesAreWritten() {
        assertTrue(RetroArchHotkeys.changes(values, mapOf("input_save_state_btn" to "103")).isEmpty())
        // On a fresh RetroArch, Loadout's set brings the settings that go with a menu hotkey.
        val fresh = RetroArchHotkeys.changes(emptyMap(), RetroArchHotkeys.defaults)
        assertEquals(RetroArchHotkeys.defaults.size + 3, fresh.size)
        assertEquals("0", fresh["input_menu_toggle_gamepad_combo"])
        assertEquals("true", fresh["quit_press_twice"])
        // Without a menu hotkey, RetroArch's own way into its menu is left switched on.
        val noMenu = RetroArchHotkeys.changes(emptyMap(), mapOf(RetroArchHotkeys.ENABLE to "109", "input_save_state_btn" to "103"))
        assertEquals(setOf(RetroArchHotkeys.ENABLE, "input_save_state_btn"), noMenu.keys)
        val addMenu = RetroArchHotkeys.changes(values, mapOf(RetroArchHotkeys.MENU to "100"))
        assertEquals(4, addMenu.size)
    }

    @Test
    fun writingLeavesEveryOtherLineAlone() {
        val merged = CfgMerge.merge(cfg, RetroArchCfg.patch(mapOf("input_save_state_btn" to "h0up", "input_rewind_btn" to "104")))
        assertTrue(merged.text.contains("input_save_state_btn = \"h0up\""))
        assertTrue(merged.text.contains("input_rewind_btn = \"104\""))
        assertTrue(merged.text.contains("video_driver = \"vulkan\""))
        assertTrue(merged.text.contains("# a comment = \"ignored\""))
        assertEquals(2, merged.changes.size)
    }

    @Test
    fun theMenusLookFollowsTheChosenStyle() {
        val xmb = RetroArchLook.rows(mapOf("menu_driver" to "xmb", "xmb_menu_color_theme" to "4", "xmb_theme" to "2"), emptyMap())
        assertEquals(listOf("Menu style", "XMB colour", "XMB icons"), xmb.map { it.title })
        assertEquals(listOf("XMB", "Electric Blue", "FlatUX"), xmb.map { it.titleOf(it.value) })

        val named = mapOf("menu_driver" to "xmb", "ozone_menu_color_theme" to "nord")
        val toOzone = RetroArchLook.rows(named, mapOf("menu_driver" to "ozone"))
        assertEquals(listOf("Menu style", "Ozone colour"), toOzone.map { it.title })
        assertTrue(toOzone[0].changed)
        assertEquals("Nord", toOzone[1].titleOf(toOzone[1].value))
    }

    @Test
    fun aValueIsWrittenInTheSpellingTheFileUses() {
        // Newer RetroArch names Ozone's colour; older numbers it.
        assertEquals(
            mapOf("menu_driver" to "ozone", "ozone_menu_color_theme" to "dracula"),
            RetroArchLook.changes(
                mapOf("menu_driver" to "xmb", "ozone_menu_color_theme" to "nord"),
                mapOf("menu_driver" to "ozone", "ozone_menu_color_theme" to "7"),
            ),
        )
        assertEquals(
            mapOf("ozone_menu_color_theme" to "7"),
            RetroArchLook.changes(mapOf("menu_driver" to "ozone", "ozone_menu_color_theme" to "1"), mapOf("ozone_menu_color_theme" to "7")),
        )
        assertTrue(
            RetroArchLook.changes(
                mapOf("menu_driver" to "xmb", "xmb_menu_color_theme" to "4"),
                mapOf("menu_driver" to "xmb", "xmb_menu_color_theme" to "4"),
            ).isEmpty(),
        )
    }
}
