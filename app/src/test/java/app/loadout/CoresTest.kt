package app.loadout

import app.loadout.storage.CoreNeed
import app.loadout.storage.Cores
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoresTest {
    @Test
    fun theCoreIsReadFromTheCommandEsdeLaunchesWith() {
        val command = "%EMULATOR_RETROARCH% %EXTRA_CONFIGFILE%=/storage/emulated/0/Android/data/%ANDROIDPACKAGE%/files/retroarch.cfg " +
            "%EXTRA_LIBRETRO%=snes9x_libretro_android.so %EXTRA_ROM%=%ROM%"
        assertEquals("snes9x_libretro_android.so", Cores.fileIn(command))
        assertEquals("mupen64plus_next_gles3_libretro_android.so", Cores.fileIn("x %EXTRA_LIBRETRO%=mupen64plus_next_gles3_libretro_android.so y"))
        // A standalone emulator's command names no core.
        assertEquals(null, Cores.fileIn("%EMULATOR_DOLPHIN% %ACTION%=android.intent.action.MAIN %DATA%=%ROMSAF%"))
        assertEquals(
            "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/snes9x_libretro_android.so.zip",
            Cores.url("snes9x_libretro_android.so"),
        )
    }

    @Test
    fun onlyAPlainCoreFileNameIsAccepted() {
        assertTrue(Cores.isCoreFile("genesis_plus_gx_libretro_android.so"))
        assertFalse(Cores.isCoreFile("../genesis_plus_gx_libretro_android.so"))
        assertFalse(Cores.isCoreFile("a b_libretro_android.so"))
        assertFalse(Cores.isCoreFile("x_libretro_android.so; rm -rf /"))
    }

    @Test
    fun aCoreSharedBySeveralSystemsIsInstalledOnce() {
        val merged = Cores.merge(
            listOf(
                CoreNeed("gambatte_libretro_android.so", "Gambatte", listOf("GB")),
                CoreNeed("snes9x_libretro_android.so", "Snes9x - Current", listOf("SNES")),
                CoreNeed("gambatte_libretro_android.so", "Gambatte", listOf("GBC")),
            ),
        )
        assertEquals(listOf("gambatte_libretro_android.so", "snes9x_libretro_android.so"), merged.map { it.file })
        assertEquals(listOf("GB", "GBC"), merged.first().systems)
    }

    @Test
    fun theScriptInstallsEachCoreAndComesBack() {
        val script = Cores.script(
            pkg = "com.retroarch.aarch64",
            staged = listOf("/storage/emulated/0/Loadout/.cores/snes9x_libretro_android.so"),
            folder = "/storage/emulated/0/Android/data/com.retroarch.aarch64/files/loadout-cores",
            back = "app.loadout/app.loadout.MainActivity",
        )
        val target = "'/storage/emulated/0/Android/data/com.retroarch.aarch64/files/loadout-cores/snes9x_libretro_android.so'"
        assertTrue("cp -f '/storage/emulated/0/Loadout/.cores/snes9x_libretro_android.so' $target" in script)
        assertTrue("am start -n 'com.retroarch.aarch64/com.retroarch.browser.debug.CoreSideloadActivity' --es LIBRETRO $target" in script)
        // RetroArch is closed after each core, and the copy Loadout staged is taken away again.
        assertTrue("am force-stop 'com.retroarch.aarch64'" in script)
        assertTrue("rm -f $target" in script)
        assertTrue(script.trim().endsWith("am start -n 'app.loadout/app.loadout.MainActivity' --activity-single-top --activity-reorder-to-front >/dev/null 2>&1"))
        // The line it prints for each core is the one results() reads.
        assertTrue("echo 'core:'\$ok':snes9x_libretro_android.so'" in script)
    }

    @Test
    fun theOutcomeIsReadBackAndPutInWords() {
        val results = Cores.results("core:1:snes9x_libretro_android.so\nnoise\ncore:0:mgba_libretro_android.so\n")
        assertEquals(mapOf("snes9x_libretro_android.so" to true, "mgba_libretro_android.so" to false), results)
        assertEquals("Installed 9 cores.", Cores.summary(9, emptyList(), emptyList()))
        assertEquals("Installed 1 core.", Cores.summary(1, emptyList(), emptyList()))
        val mixed = Cores.summary(2, listOf("mGBA"), listOf("MAME - Current"))
        assertTrue(mixed.startsWith("Installed 2 cores. RetroArch didn't take mGBA."))
        assertTrue(mixed.endsWith("Couldn't download MAME - Current."))
        assertEquals("There were no cores to install.", Cores.summary(0, emptyList(), emptyList()))
    }
}
