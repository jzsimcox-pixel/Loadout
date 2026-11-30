package app.loadout

import app.loadout.data.Source
import app.loadout.install.DriverFit
import app.loadout.install.DriverGuide
import app.loadout.install.GitHubReleases
import app.loadout.install.UpdateStatus
import app.loadout.install.Updates
import app.loadout.storage.Keeper
import app.loadout.storage.ResolutionFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ToolsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun chipsetsMapToTheirGraphicsChip() {
        assertEquals(740, DriverGuide.adreno("QCS8550"))
        assertEquals(830, DriverGuide.adreno("sm8750"))
        assertNull(DriverGuide.adreno("MT6789"))
    }

    @Test
    fun driverNotesAreReadForTheSeriesOrTheModel() {
        assertEquals(DriverFit.LISTED, DriverGuide.fit("Qualcomm Driver v840. For a7xx. Maybe a6xx.", 740))
        assertEquals(DriverFit.LISTED, DriverGuide.fit("Turnip for A6XX", 650))
        assertEquals(DriverFit.OTHER, DriverGuide.fit("Revision 7: a710 and a720 can use the Gmem driver", 740))
        assertEquals(DriverFit.LISTED, DriverGuide.fit("a8xx beta, plus a710/a720 and an a830v2 hack", 830))
        assertEquals(DriverFit.LISTED, DriverGuide.fit("Tested on Adreno 740", 740))
        assertEquals(DriverFit.UNSAID, DriverGuide.fit("v26.0.0 general fixes", 740))
        assertEquals(DriverFit.UNSAID, DriverGuide.fit("For a7xx", null))
    }

    @Test
    fun releaseListsCarryTitlesAndNotes() {
        val list = GitHubReleases.parseList(
            """[{"tag_name":"v840","name":"Qualcomm Driver v840","body":"For a7xx.",
                "assets":[{"name":"v840.zip","browser_download_url":"https://example.com/v840.zip"}]},
               {"tag_name":"old","name":null,"body":null,"assets":[]}]""",
        )
        assertEquals(listOf("v840", "old"), list.map { it.tag })
        assertEquals("Qualcomm Driver v840", list[0].name)
        assertNull(list[1].body)
    }

    @Test
    fun theNewestReleaseIsNamedWithoutDownloadingIt() {
        val github = Source("github", repo = "a/b")
        assertEquals("v9", Updates.latest(github, { _, _ -> """{"tag_name":"v9"}""" }, { null }))

        val page = Source("direct", url = "https://x.org/get/", find = "/files/[0-9_]+/app\\.apk")
        assertEquals(
            "https://x.org/files/1_2/app.apk",
            Updates.latest(page, { _, _ -> """<a href="/files/1_2/app.apk">""" }, { null }),
        )

        val fixed = Source("direct", url = "https://x.org/", apk = "https://x.org/app.apk")
        assertEquals("\"abc\"", Updates.latest(fixed, { _, _ -> throw AssertionError("page read") }, { "\"abc\"" }))
    }

    @Test
    fun aReleaseIsComparedWithTheOneLastSeen() {
        assertEquals(UpdateStatus.CURRENT, Updates.compare("v9", "v9"))
        assertEquals(UpdateStatus.AVAILABLE, Updates.compare("v8", "v9"))
        assertEquals(UpdateStatus.UNCHECKED, Updates.compare(null, "v9"))
    }

    @Test
    fun resolutionSettingsAreScaledToTheScreen() {
        // Tuned for 1080 pixels; a 1440-pixel screen is a third taller.
        val taller = 1440.0 / 1080
        assertEquals("7", ResolutionFit.scale("5", taller))
        assertEquals("4", ResolutionFit.scale("3", taller))
        assertEquals("3.5", ResolutionFit.scale("2.5", taller))
        assertEquals("1", ResolutionFit.scale("3", 0.2))
        assertEquals("1.5", ResolutionFit.scale("2.5", 720.0 / 1080))
        assertEquals("2", ResolutionFit.scale("2.5", 864.0 / 1080))
        assertEquals("2.0", ResolutionFit.scale("2.5", 864.0 / 1080, keepPoint = true))

        val cfg = "a = \"1\"\nswanstation_GPU_ResolutionScale = \"5\"\nb = \"5\"\n"
        assertEquals(cfg.replace("\"5\"\nb", "\"7\"\nb"), ResolutionFit.apply(cfg, listOf("swanstation_GPU_ResolutionScale"), taller))
        val ini = "[Settings]\nInternalResolution = 3\nShowFPS = True\n"
        assertEquals("[Settings]\nInternalResolution = 4\nShowFPS = True\n", ResolutionFit.apply(ini, listOf("InternalResolution"), taller))
        val json = "{\n  \"global\": {\n    \"upscaleFloat\": 2.5,\n    \"osdScale\": 65\n  }\n}"
        assertEquals(json.replace("2.5", "3.5"), ResolutionFit.apply(json, listOf("upscaleFloat"), taller, keepPoint = true))
        // The screen the settings were tuned on changes nothing.
        assertEquals(ini, ResolutionFit.apply(ini, listOf("InternalResolution"), 1.0))
    }

    @Test
    fun anEmulatorsFolderIsCopiedWithoutItsCaches() {
        val source = temp.newFolder("files")
        File(source, "memcards").mkdirs()
        File(source, "memcards/Mcd001.ps2").writeText("save data")
        File(source, "settings.ini").writeText("a=1")
        File(source, "cache").mkdirs()
        File(source, "cache/big.bin").writeText("x".repeat(5000))

        val measured = Keeper.measure(source)!!
        assertEquals(2, measured.files)
        assertEquals(12L, measured.bytes)
        assertNull(Keeper.measure(File(source, "missing")))

        val kept = temp.newFolder("Kept")
        val first = Keeper.keep(source, kept, "ARMSX2")
        assertEquals("save data", File(first, "memcards/Mcd001.ps2").readText())
        assertTrue(File(first, "settings.ini").isFile)
        assertTrue(!File(first, "cache").exists())
        // The originals are untouched, and a second copy never replaces the first.
        assertTrue(File(source, "memcards/Mcd001.ps2").isFile)
        assertEquals("ARMSX2 2", Keeper.keep(source, kept, "ARMSX2").name)
    }
}
