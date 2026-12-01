package app.loadout

import app.loadout.data.OverlayList
import app.loadout.storage.OverlayPresets
import app.loadout.storage.RetroArchCfg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OverlayPresetsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val catalog = OverlayList.parse(File("src/main/assets/overlays.json").readText())
    private val overlayDir = "/data/user/0/com.retroarch.aarch64/overlays"

    private fun write(root: File, path: String, text: String): File =
        File(root, path).also {
            it.parentFile?.mkdirs()
            it.writeText(text)
        }

    @Test
    fun theBundledListIsWellFormedAndEveryOverlayHasItsPicture() {
        assertTrue(catalog.overlays.isNotEmpty())
        assertEquals(catalog.overlays.size, catalog.overlays.map { it.id }.toSet().size)
        val reserved = setOf(OverlayPresets.OFF, OverlayPresets.SAME, OverlayPresets.OWN, OverlayPresets.ALL)
        for (overlay in catalog.overlays) {
            assertTrue(overlay.id, overlay.path.endsWith(".cfg") && !overlay.path.startsWith("/"))
            assertFalse(overlay.id, overlay.id in reserved)
        }
        // The pictures are made by tools/overlay_pictures.py, one for each and none left over.
        assertEquals(catalog.overlays.map { "${it.id}.webp" }.toSet(), File("src/main/assets/overlays").list()!!.toSet())
    }

    @Test
    fun whatIsSetNowIsRecognised() {
        val gb = catalog.byId("gb")!!
        val shown = OverlayPresets.settings(gb, "$overlayDir/")
        assertEquals("$overlayDir/borders/gb.cfg", shown[OverlayPresets.PATH])
        assertEquals("gb", OverlayPresets.current(shown, catalog, core = false))
        assertEquals("gb", OverlayPresets.current(shown, catalog, core = true))
        // This bezel's opening is not a whole number of game pixels, so it comes with scaling off.
        assertEquals("false", shown["video_scale_integer"])
        // Without that, whether it is in place depends on what the core inherits from retroarch.cfg.
        val bare = shown - "video_scale_integer"
        assertEquals("gb", OverlayPresets.current(bare, catalog, core = true, inherited = mapOf("video_scale_integer" to "false")))
        assertEquals(OverlayPresets.OWN, OverlayPresets.current(bare, catalog, core = true, inherited = mapOf("video_scale_integer" to "true")))
        // RetroArch as it comes: touch controls that hide on a handheld. Not one of Loadout's.
        val fresh = mapOf(
            "input_overlay_enable" to "true",
            "input_overlay" to "$overlayDir/gamepads/neo-retropad/neo-retropad.cfg",
            "input_overlay_hide_when_gamepad_connected" to "true",
        )
        assertEquals(OverlayPresets.OWN, OverlayPresets.current(fresh, catalog, core = false))
        // A bezel that would hide whenever the handheld's buttons are there is not really on.
        assertEquals(OverlayPresets.OWN, OverlayPresets.current(shown + ("input_overlay_hide_when_gamepad_connected" to "true"), catalog, core = false))
        assertEquals(OverlayPresets.OFF, OverlayPresets.current(mapOf("input_overlay_enable" to "false"), catalog, core = false))
        // A core's file that says nothing about overlays follows all cores.
        assertEquals(OverlayPresets.SAME, OverlayPresets.current(mapOf("video_smooth" to "true"), catalog, core = true))
        assertEquals(OverlayPresets.OFF, OverlayPresets.current(mapOf("input_overlay_enable" to "false"), catalog, core = true))
    }

    @Test
    fun eachCoreGetsARowAndOnlyRealChangesCount() {
        val config = temp.newFolder("config")
        File(config, "Gambatte").mkdirs()
        write(config, "mGBA/mGBA.cfg", RetroArchCfg.patch(OverlayPresets.settings(catalog.byId("gba")!!, overlayDir)) + "\n")
        File(config, "remaps").mkdirs()
        val values = mapOf("input_overlay_enable" to "false")

        val picks = mapOf(OverlayPresets.ALL to OverlayPresets.OFF, "Gambatte" to "gb", "mGBA" to "gba")
        val rows = OverlayPresets.rows(values, config, catalog, mapOf("Gambatte" to "Game Boy and Game Boy Color"), picks)
        assertEquals(listOf("All cores", "Gambatte", "mGBA"), rows.map { it.title })
        assertEquals(listOf(OverlayPresets.OFF, OverlayPresets.SAME, "gba"), rows.map { it.current })
        assertTrue(rows[1].note, rows[1].note.startsWith("Game Boy and Game Boy Color. Applying also turns whole-number scaling off"))
        // All cores can be off but never "same"; a core can be either.
        assertFalse(rows[0].choices.any { it.value == OverlayPresets.SAME })
        assertEquals("Same as all cores", rows[1].titleOf(OverlayPresets.SAME))
        assertEquals(mapOf("Gambatte" to "gb"), OverlayPresets.changes(values, config, catalog, picks))
        // For all cores a bezel is four settings, and off is one.
        assertEquals(4, OverlayPresets.forAll("tv", catalog, overlayDir).size)
        // A bezel set before Loadout knew it needed scaling off is offered again, so it can be put right.
        write(config, "Gambatte/Gambatte.cfg", RetroArchCfg.patch(OverlayPresets.settings(catalog.byId("gb")!!, overlayDir) - "video_scale_integer") + "\n")
        val scaled = values + ("video_scale_integer" to "true")
        assertEquals(OverlayPresets.OWN, OverlayPresets.rows(scaled, config, catalog, emptyMap(), emptyMap())[1].current)
        assertEquals(mapOf("Gambatte" to "gb"), OverlayPresets.changes(scaled, config, catalog, mapOf("Gambatte" to "gb")))
        assertEquals(mapOf("input_overlay_enable" to "false"), OverlayPresets.forAll(OverlayPresets.OFF, catalog, overlayDir))
    }

    @Test
    fun aCoresChangeGoesIntoItsOwnFileAndLeavesTheRestAlone() {
        val config = temp.newFolder("config")
        val file = write(config, "Gambatte/Gambatte.cfg", "video_smooth = \"true\"\ninput_overlay_opacity = \"0.500000\"\n")

        assertEquals(emptyList<String>(), OverlayPresets.apply(config, overlayDir, catalog, mapOf("Gambatte" to "gb", OverlayPresets.ALL to "tv")))
        val written = RetroArchCfg.read(file.readText())
        assertEquals("true", written["video_smooth"])
        assertEquals("1.000000", written["input_overlay_opacity"])
        assertEquals("$overlayDir/borders/gb.cfg", written["input_overlay"])
        assertEquals("false", written["input_overlay_hide_when_gamepad_connected"])
        assertTrue(File(file.path + ".loadout-backup").readText().contains("0.500000"))
        // All cores is retroarch.cfg's business, so no folder is made for it here.
        assertEquals(listOf("Gambatte"), config.list()!!.toList())

        assertEquals("false", written["video_scale_integer"])

        // Off keeps only the switch, so the core shows nothing whatever all cores have.
        OverlayPresets.apply(config, overlayDir, catalog, mapOf("Gambatte" to OverlayPresets.OFF))
        assertEquals("video_smooth = \"true\"\ninput_overlay_enable = \"false\"\n", file.readText())
        // Same as all cores takes every overlay line back out.
        OverlayPresets.apply(config, overlayDir, catalog, mapOf("Gambatte" to OverlayPresets.SAME))
        assertEquals("video_smooth = \"true\"\n", file.readText())

        // A core with no file of its own gets one holding just the overlay.
        OverlayPresets.apply(config, overlayDir, catalog, mapOf("Snes9x" to "tv"))
        assertEquals("tv", OverlayPresets.current(RetroArchCfg.read(File(config, "Snes9x/Snes9x.cfg").readText()), catalog, core = true))
        assertEquals("", OverlayPresets.edit("", emptyMap(), listOf("a")))
    }
}
