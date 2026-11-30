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
        assertEquals("Game Boy and Game Boy Color", rows[1].note)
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
