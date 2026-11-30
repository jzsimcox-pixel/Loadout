package app.loadout

import app.loadout.data.ShaderList
import app.loadout.storage.ShaderPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ShaderPresetsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val catalog = ShaderList.parse(File("src/main/assets/shaders.json").readText())
    private val shaderDir = "/data/user/0/com.retroarch.aarch64/shaders"

    private fun write(root: File, path: String, text: String): File =
        File(root, path).also {
            it.parentFile?.mkdirs()
            it.writeText(text)
        }

    @Test
    fun theBundledListIsWellFormed() {
        val looks = setOf("crt", "crt-curved", "lcd", "dmg", "pocket", "scanlines", "sharp")
        assertTrue(catalog.shaders.isNotEmpty())
        assertEquals(catalog.shaders.size, catalog.shaders.map { it.id }.toSet().size)
        for (shader in catalog.shaders) {
            assertTrue(shader.id, shader.path.endsWith(".slangp") && !shader.path.startsWith("/"))
            assertTrue(shader.id, shader.look in looks)
            assertTrue(shader.id, shader.id != ShaderPresets.NONE && shader.id != ShaderPresets.OWN)
        }
        assertTrue(catalog.cores.isNotEmpty())
    }

    @Test
    fun everyShaderOnTheListHasItsPicture() {
        // The pictures are the shaders' own output, made by tools/shader_pictures.py.
        val pictures = File("src/main/assets/shaders")
        for (id in catalog.shaders.map { it.id } + ShaderPresets.NONE) {
            val picture = File(pictures, "$id.webp")
            assertTrue("no picture for $id", picture.isFile && picture.length() > 0)
        }
        // And none is left behind for a shader that is no longer offered.
        val wanted = (catalog.shaders.map { it.id } + ShaderPresets.NONE).map { "$it.webp" }.toSet()
        assertEquals(wanted, pictures.list()!!.toSet())
    }

    @Test
    fun theGameBoyShaderSwitchesOffTheCoresOwnColouring() {
        val config = temp.newFolder("config")
        val options = write(config, "Gambatte/Gambatte.opt", "gambatte_gb_colorization = \"internal\"\ngambatte_mix_frames = \"disabled\"\n")
        File(config, "mGBA").mkdirs()

        // The row says so before anything is written.
        val rows = ShaderPresets.rows(config, catalog, mapOf("Gambatte" to "gameboy", "mGBA" to "gameboy"))
        assertTrue(rows.first { it.key == "Gambatte" }.note.contains("switches off the core's own"))
        assertFalse(rows.first { it.key == "mGBA" }.note.contains("switches off"))

        assertEquals(emptyList<String>(), ShaderPresets.apply(config, shaderDir, catalog, mapOf("Gambatte" to "gameboy", "mGBA" to "gameboy")))
        assertEquals("gambatte_gb_colorization = \"disabled\"\ngambatte_mix_frames = \"disabled\"\n", options.readText())
        assertTrue(File(options.path + ".loadout-backup").readText().contains("internal"))
        // A core the shader has nothing to say about gets its preset and no options file.
        assertTrue(File(config, "mGBA/mGBA.slangp").isFile)
        assertFalse(File(config, "mGBA/mGBA.opt").exists())

        // Any other shader leaves the core's options alone.
        ShaderPresets.apply(config, shaderDir, catalog, mapOf("Gambatte" to "lcd3x"))
        assertTrue(options.readText().contains("disabled"))
        // A core with no options file yet gets one holding just this.
        assertEquals("a = \"1\"\n", ShaderPresets.withOptions("", mapOf("a" to "1")))
        assertEquals("b = \"2\"\na = \"1\"\n", ShaderPresets.withOptions("b = \"2\"", mapOf("a" to "1")))
    }

    @Test
    fun wholeNumberScalingIsARowOfItsOwn() {
        val config = temp.newFolder("config")
        val row = ShaderPresets.scalingRow(mapOf("video_scale_integer" to "false"), emptyMap())
        assertEquals("Off", row.titleOf(row.value))
        assertEquals(emptyMap<String, String>(), ShaderPresets.scalingChange(mapOf("video_scale_integer" to "false"), mapOf(ShaderPresets.SCALING to "false")))
        assertEquals(mapOf("video_scale_integer" to "true"), ShaderPresets.scalingChange(emptyMap(), mapOf(ShaderPresets.SCALING to "true")))
        // It is a line of retroarch.cfg, so it is never mistaken for a core's preset.
        assertEquals(emptyMap<String, String>(), ShaderPresets.changes(config, catalog, mapOf(ShaderPresets.SCALING to "true")))
    }

    @Test
    fun aPresetPointsAtTheShaderAndCarriesItsSettings() {
        val trinitron = catalog.byId("trinitron")!!
        assertEquals(
            "#reference \"$shaderDir/shaders_slang/crt/crt-gdv-mini-ultra-trinitron.slangp\"\nwarpY = \"0.000000\"\n",
            ShaderPresets.text(trinitron, "$shaderDir/"),
        )
    }

    @Test
    fun eachCoreShowsThePresetItHas() {
        val config = temp.newFolder("config")
        write(config, "global.slangp", "#reference \"/somewhere/else/shaders_slang/crt/zfast-crt.slangp\"\n")
        write(config, "Snes9x/Snes9x.slangp", "shaders = \"2\"\nshader0 = \"my-own.slang\"\n")
        write(config, "Snes9x/Snes9x.opt", "snes9x_overclock = \"disabled\"\n")
        File(config, "Gambatte").mkdirs()
        File(config, "remaps").mkdirs()

        val rows = ShaderPresets.rows(config, catalog, mapOf("Gambatte" to "gameboy"))
        assertEquals(listOf("All cores", "Gambatte", "Snes9x"), rows.map { it.title })
        // A preset is recognised wherever RetroArch keeps its shaders.
        assertEquals(listOf("zfast-crt", ShaderPresets.NONE, ShaderPresets.OWN), rows.map { it.current })
        assertEquals("Game Boy", rows[1].titleOf(rows[1].value))
        assertTrue(rows[1].changed)
        // The systems the core plays, then what else picking this shader does.
        assertTrue(rows[1].note, rows[1].note.startsWith("Game Boy and Game Boy Color. Applying also switches off"))
        assertEquals("Game Boy and Game Boy Color", ShaderPresets.rows(config, catalog, emptyMap())[1].note)
        // A preset of the user's own is offered back, so it can be kept.
        assertEquals("Your own preset", rows[2].titleOf(rows[2].value))
        assertFalse(rows[0].choices.any { it.value == ShaderPresets.OWN })

        val picks = mapOf(ShaderPresets.ALL to "zfast-crt", "Gambatte" to "gameboy", "Snes9x" to ShaderPresets.OWN)
        assertEquals(mapOf("Gambatte" to "gameboy"), ShaderPresets.changes(config, catalog, picks))
    }

    @Test
    fun writingKeepsTheFirstOriginalBesideIt() {
        val config = temp.newFolder("config2")
        val own = "shaders = \"1\"\nshader0 = \"my-own.slang\"\n"
        write(config, "Snes9x/Snes9x.slangp", own)
        write(config, "global.slangp", "#reference \"$shaderDir/shaders_slang/crt/zfast-crt.slangp\"\n")

        val first = mapOf("Snes9x" to "crt-geom", "Gambatte" to "gameboy", ShaderPresets.ALL to ShaderPresets.NONE)
        assertTrue(ShaderPresets.apply(config, shaderDir, catalog, first).isEmpty())
        assertEquals("#reference \"$shaderDir/shaders_slang/crt/crt-geom.slangp\"\n", File(config, "Snes9x/Snes9x.slangp").readText())
        assertEquals(own, File(config, "Snes9x/Snes9x.slangp.loadout-backup").readText())
        // A core that had no folder gets one.
        assertEquals("gameboy", ShaderPresets.current(File(config, "Gambatte/Gambatte.slangp"), catalog))
        // None leaves no preset, with the old one kept beside where it was.
        assertFalse(File(config, "global.slangp").exists())
        assertTrue(File(config, "global.slangp.loadout-backup").isFile)

        // Changing again does not write over the first original.
        assertTrue(ShaderPresets.apply(config, shaderDir, catalog, mapOf("Snes9x" to ShaderPresets.NONE)).isEmpty())
        assertFalse(File(config, "Snes9x/Snes9x.slangp").exists())
        assertEquals(own, File(config, "Snes9x/Snes9x.slangp.loadout-backup").readText())
        assertEquals(listOf("nope"), ShaderPresets.apply(config, shaderDir, catalog, mapOf("nope" to "not-a-shader")))
        assertTrue(ShaderPresets.changes(config, catalog, mapOf("Snes9x" to ShaderPresets.NONE)).isEmpty())
    }
}
