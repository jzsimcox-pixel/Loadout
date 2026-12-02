package app.loadout

import app.loadout.data.AssetRule
import app.loadout.data.Recipes
import app.loadout.device.Chipsets
import app.loadout.install.GitHubReleases
import app.loadout.install.ReleaseAsset
import app.loadout.storage.CardScanner
import app.loadout.storage.FolderPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class InstallTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val catalog = Recipes.parse(File("src/main/assets/recipes.json").readText())

    private fun assets(vararg names: String) = names.map { ReleaseAsset(it, "https://example.invalid/$it") }

    @Test
    fun parsesAReleaseAndIgnoresUnknownFields() {
        val release = GitHubReleases.parse(
            """{"tag_name":"1.2","prerelease":false,"extra":1,
               "assets":[{"name":"app.apk","browser_download_url":"https://example.invalid/app.apk","size":5,"other":true}]}""",
        )
        assertEquals("1.2", release.tag)
        assertEquals("app.apk", release.assets.single().name)
    }

    @Test
    fun singleApkIsPickedWithoutRules() {
        val picked = GitHubReleases.pickAsset(assets("notes.txt", "WatermelonDS-0.8.0.apk"), emptyList(), 33)
        assertEquals("WatermelonDS-0.8.0.apk", picked?.name)
    }

    @Test
    fun ruleSelectsTheNamedVariant() {
        val picked = GitHubReleases.pickAsset(
            assets("azahar-android-googleplay-1.apk", "azahar-android-vanilla-1.apk"),
            listOf(AssetRule("vanilla")),
            33,
        )
        assertEquals("azahar-android-vanilla-1.apk", picked?.name)
    }

    @Test
    fun sdkRulesChooseTheNewestBuildTheDeviceCanRun() {
        val files = assets(
            "ARMSX2-2.7-a11-armv8.2-sdk30.apk",
            "ARMSX2-2.7-a13-armv8.2-sdk33.apk",
            "ARMSX2-2.7-a15-armv8.2-sdk35.apk",
            "ARMSX2-2.7-legacy-armv8.0-sdk26.apk",
        )
        val rules = catalog.byId("ps2")!!.emulator.source!!.assets
        assertEquals("ARMSX2-2.7-a13-armv8.2-sdk33.apk", GitHubReleases.pickAsset(files, rules, 33)?.name)
        assertEquals("ARMSX2-2.7-a13-armv8.2-sdk33.apk", GitHubReleases.pickAsset(files, rules, 34)?.name)
        assertEquals("ARMSX2-2.7-a15-armv8.2-sdk35.apk", GitHubReleases.pickAsset(files, rules, 35)?.name)
        assertEquals("ARMSX2-2.7-a11-armv8.2-sdk30.apk", GitHubReleases.pickAsset(files, rules, 30)?.name)
    }

    @Test
    fun noApkMeansNothingIsPicked() {
        assertNull(GitHubReleases.pickAsset(assets("app.zip", "app.exe"), emptyList(), 33))
        assertNull(GitHubReleases.pickAsset(assets("other.apk"), listOf(AssetRule("vanilla")), 33))
    }

    @Test
    fun folderSystemsCountFoldersAsGames() {
        val card = temp.root
        File(card, "ROMs/ps3/Game One/PS3_GAME").mkdirs()
        File(card, "ROMs/ps3/Game Two").mkdirs()
        File(card, "ROMs/ps3/Game Three.iso").apply { parentFile?.mkdirs(); writeText("x") }
        File(card, "ROMs/ps3/readme.txt").writeText("x")
        assertEquals(3, CardScanner.scan(card, catalog).gamesFor("ps3"))
    }

    @Test
    fun plansOnlyMissingFoldersAndCreatesThem() {
        val card = temp.root
        File(card, "ROMs/nes").mkdirs()
        val scan = CardScanner.scan(card, catalog)
        val plan = FolderPlanner.plan(card, scan, catalog, setOf("nes", "snes", "ps2"))
        assertEquals(listOf("snes", "ps2"), plan.map { it.name })
        assertTrue(plan.all { it.parentFile?.name == "ROMs" })
        assertTrue(FolderPlanner.create(plan).isEmpty())
        assertTrue(File(card, "ROMs/snes").isDirectory)
        assertTrue(FolderPlanner.plan(card, CardScanner.scan(card, catalog), catalog, setOf("nes", "snes", "ps2")).isEmpty())
    }

    @Test
    fun emptyCardGetsARomsFolderPlanned() {
        val card = temp.root
        val plan = FolderPlanner.plan(card, CardScanner.scan(card, catalog), catalog, setOf("gba"))
        assertEquals(File(card, "ROMs/gba"), plan.single())
    }

    @Test
    fun chipsetCodesGetFriendlyNames() {
        assertEquals("Snapdragon 8 Gen 2 (QCS8550)", Chipsets.friendly("QTI QCS8550"))
        assertEquals("Snapdragon 8 Elite (SM8750)", Chipsets.friendly("Qualcomm SM8750"))
        assertEquals("MediaTek MT6893", Chipsets.friendly("MediaTek MT6893"))
    }
}

class AppMatcherTest {
    private fun emulator(name: String, vararg appNames: String) =
        app.loadout.data.Emulator(name = name, appNames = appNames.toList())

    @Test
    fun matchesByVisibleNameIgnoringCaseAndPunctuation() {
        assertTrue(app.loadout.install.AppMatcher.matches(emulator("Azahar"), "Azahar"))
        assertTrue(app.loadout.install.AppMatcher.matches(emulator("WatermelonDS"), "watermelon DS"))
        assertTrue(app.loadout.install.AppMatcher.matches(emulator("RetroArch (Mupen64Plus-Next)"), "RetroArch"))
    }

    @Test
    fun matchesListedAlternativeNames() {
        assertTrue(app.loadout.install.AppMatcher.matches(emulator("Dolphin", "Dolphin Emulator"), "Dolphin Emulator"))
        assertTrue(app.loadout.install.AppMatcher.matches(emulator("PPSSPP", "PPSSPP Gold"), "PPSSPP Gold"))
    }

    @Test
    fun doesNotMatchOtherApps() {
        assertEquals(false, app.loadout.install.AppMatcher.matches(emulator("Eden"), "Garden Planner"))
        assertEquals(false, app.loadout.install.AppMatcher.matches(emulator("Azahar"), ""))
        assertEquals(false, app.loadout.install.AppMatcher.matches(emulator("Dolphin"), "Dolphin Browser"))
    }
}

class BracketNameTest {
    @Test
    fun bracketedBuildQualifiersStillMatch() {
        val retroarch = app.loadout.data.Emulator(name = "RetroArch")
        assertTrue(app.loadout.install.AppMatcher.matches(retroarch, "RetroArch (AArch64)"))
        assertTrue(app.loadout.install.AppMatcher.matches(retroarch, "RetroArch [nightly]"))
        assertEquals(false, app.loadout.install.AppMatcher.matches(retroarch, "RetroArch Companion"))
    }
}

class SourceTest {
    private val catalog = Recipes.parse(File("src/main/assets/recipes.json").readText())

    private fun source(systemId: String) = catalog.byId(systemId)!!.emulator.source!!

    @Test
    fun directSourcesReadTheNewestFileOffTheOfficialPage() {
        val retroarch = """<a href="https://buildbot.libretro.com/stable/1.22.2/android/RetroArch.apk">32</a>
            <a href="https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_aarch64.apk">64</a>"""
        assertEquals(
            "https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_aarch64.apk",
            app.loadout.install.DirectSource.resolve(source("nes")) { retroarch },
        )
        // Dolphin's page turns apps away, so the newest release name is read from its GitHub tags.
        val tags = """[{"name":"2609","commit":{}},{"name":"2609b"},{"name":"5.0-rc"},{"name":"2609a"},{"name":"2512"}]"""
        var asked = ""
        val dolphin = app.loadout.install.DirectSource.resolve(source("gc")) {
            asked = it
            tags
        }
        assertEquals("https://dl.dolphin-emu.org/releases/2609b/dolphin-2609b.apk", dolphin)
        assertEquals("https://api.github.com/repos/dolphin-emu/dolphin/tags?per_page=100", asked)
        assertTrue(app.loadout.install.DirectSource.addressNamesVersion(source("gc")))
        assertTrue(!app.loadout.install.DirectSource.addressNamesVersion(source("psx")))
        // A link written without the site's name is completed from the page's own address.
        val ppsspp = """<a href="/files/1_20_4/ppsspp_vr.apk">vr</a><a href="/files/1_20_4/ppsspp.apk">apk</a>"""
        val found = app.loadout.install.DirectSource.resolve(source("psp")) { ppsspp }
        assertEquals("https://www.ppsspp.org/files/1_20_4/ppsspp.apk", found)
        assertEquals("ppsspp.apk", app.loadout.install.DirectSource.fileName(found))
    }

    @Test
    fun aFixedAddressNeedsNoPage() {
        val found = app.loadout.install.DirectSource.resolve(source("psx")) { throw AssertionError("page fetched") }
        assertEquals("https://www.duckstation.org/android/duckstation-android.apk", found)
    }

    @Test
    fun aPageWithoutTheFileIsReportedNotGuessed() {
        try {
            app.loadout.install.DirectSource.resolve(source("psp")) { "<html>redesigned</html>" }
            throw AssertionError("expected a failure")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("no longer lists"))
        }
    }

    @Test
    fun giteaSourcesUseTheirOwnServer() {
        val eden = catalog.byId("switch")!!.emulator
        val source = eden.source!!
        assertTrue(source.downloadable)
        assertEquals(
            "https://git.eden-emu.dev/api/v1/repos/eden-emu/eden/releases/latest",
            GitHubReleases.latestUrl(source),
        )
    }

    @Test
    fun edenRulesPreferTheStandardBuild() {
        val rules = catalog.byId("switch")!!.emulator.source!!.assets
        fun pick(vararg names: String) =
            GitHubReleases.pickAsset(names.map { ReleaseAsset(it, "https://example.invalid/$it") }, rules, 33)?.name
        assertEquals("Eden-Android-v1-standard.apk", pick("Eden-Android-v1-legacy.apk", "Eden-Android-v1-standard.apk"))
        assertEquals("eden.apk", pick("eden-legacy.apk", "eden-genshin-spoof.apk", "eden.apk"))
    }

    @Test
    fun edenNightlyComesFromEdensOwnNightlyReleases() {
        val switch = catalog.byId("switch")!!
        val nightly = switch.alternates.first { it.name == "Eden Nightly" }
        val source = nightly.source!!
        assertEquals("https://git.eden-emu.dev/api/v1/repos/eden-ci/nightly/releases/latest", GitHubReleases.latestUrl(source))
        fun pick(vararg names: String) =
            GitHubReleases.pickAsset(names.map { ReleaseAsset(it, "https://example.invalid/$it") }, source.assets, 35)?.name
        // The build that poses as another game is published as "optimized" and is passed over.
        assertEquals(
            "Eden-Android-ef22d01ad2-standard.apk",
            pick("Eden-Android-ef22d01ad2-legacy.apk", "Eden-Android-ef22d01ad2-optimized.apk", "Eden-Android-ef22d01ad2-standard.apk"),
        )
        assertEquals(null, pick("Eden-Android-ef22d01ad2-legacy.apk", "Eden-Android-ef22d01ad2-optimized.apk"))
        // It installs as its own app beside Eden, so neither is taken for the other.
        assertEquals(true, app.loadout.install.AppMatcher.matches(nightly, "Eden Nightly"))
        assertEquals(false, app.loadout.install.AppMatcher.matches(nightly, "Eden"))
        assertEquals(false, app.loadout.install.AppMatcher.matches(switch.emulator, "Eden Nightly"))
    }

    @Test
    fun edenNightlyIsSetUpTheWayEdenIs() {
        val nightly = catalog.byId("switch")!!.alternates.first { it.name == "Eden Nightly" }
        // ES-DE has no entry of its own for the nightly app, so Loadout describes one.
        val spec = nightly.esde!!
        assertEquals("Eden Nightly (Standalone)", spec.label)
        assertTrue(spec.command.startsWith("%EMULATOR_${spec.find}% "))
        assertEquals("org.yuzu.yuzu_emu.activities.EmulationActivity", spec.activity)
        // Its settings file and its saves are found by the same rules, inside its own folder.
        val templates = app.loadout.data.Templates.parse(File("src/main/assets/templates/templates.json").readText()).emulators
        assertEquals(templates.getValue("Eden"), templates.getValue("Eden Nightly"))
        val backups = app.loadout.data.BackupMaps.parse(File("src/main/assets/backup.json").readText()).emulators
        assertEquals(backups.getValue("Eden").roots, backups.getValue("Eden Nightly").roots)
        assertTrue(backups.getValue("Eden Nightly").roots.all { "{{PKG}}" in it.path })
    }

    @Test
    fun githubSourcesUseGithub() {
        val source = catalog.byId("ps2")!!.emulator.source!!
        assertEquals("https://api.github.com/repos/ARMSX2/ARMSX2/releases/latest", GitHubReleases.latestUrl(source))
    }
}
