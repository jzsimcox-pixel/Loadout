package app.loadout

import app.loadout.data.Recipes
import app.loadout.device.DeviceProfiles
import app.loadout.install.GitHubReleases
import app.loadout.install.ReleaseAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogTest {
    private val catalog = Recipes.parse(File("src/main/assets/recipes.json").readText())

    @Test
    fun catalogHasTwentyEightUniqueSystems() {
        assertEquals(28, catalog.systems.size)
        assertEquals(28, catalog.systems.map { it.id }.toSet().size)
        assertEquals(28, catalog.systems.map { it.code }.toSet().size)
    }

    @Test
    fun everySystemHasFolderExtensionsAndEmulator() {
        for (system in catalog.systems) {
            assertTrue(system.id, system.folders.isNotEmpty())
            assertTrue(system.id, system.extensions.isNotEmpty())
            assertTrue(system.id, system.emulator.name.isNotBlank())
            assertTrue(system.id, system.kind in setOf("cart", "disc", "handheld", "dual"))
            assertTrue(system.id, system.support in setOf("full", "install-first", "experimental"))
        }
    }

    @Test
    fun noTwoSystemsShareAFolderName() {
        val all = catalog.systems.flatMap { it.folders.map(String::lowercase) }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun dualScreenSystemsAreDsAnd3ds() {
        assertEquals(setOf("nds", "n3ds"), catalog.systems.filter { it.dualScreen }.map { it.id }.toSet())
    }

    @Test
    fun everySystemHasItsConsolePicture() {
        val folder = File("src/main/assets/consoles")
        val credits = File(folder, "CREDITS.txt").readText()
        for (system in catalog.systems) {
            assertTrue(system.id, File(folder, "${system.id}.jpg").length() > 1000)
            // Each picture names where it came from and its licence.
            assertTrue(system.id, credits.contains("${system.id}.jpg\n"))
        }
        val licences = credits.split("\n").filter { it.startsWith("  by ") }
        assertEquals(catalog.systems.size, licences.size)
        assertTrue(licences.all { it.endsWith("Public domain") || it.endsWith("CC0") })
    }

    @Test
    fun everySourceIsUsable() {
        for (emulator in catalog.installable) {
            val source = emulator.source ?: continue
            when (source.type) {
                "github" -> assertTrue(emulator.name, Regex("[\\w.-]+/[\\w.-]+").matches(source.repo))
                "gitea" -> {
                    assertTrue(emulator.name, source.host.isNotBlank())
                    assertTrue(emulator.name, Regex("[\\w.-]+/[\\w.-]+").matches(source.repo))
                }
                "direct" -> {
                    assertTrue(emulator.name, source.downloadable)
                    assertTrue(emulator.name, source.url.startsWith("https://"))
                    if (source.apk.isNotBlank()) assertTrue(emulator.name, source.apk.startsWith("https://"))
                    Regex(source.find)
                    Regex(source.tagMatch)
                    if (source.tags.isNotBlank()) assertTrue(emulator.name, "{tag}" in source.apk)
                }
                "page" -> assertTrue(emulator.name, source.url.startsWith("https://"))
                else -> throw AssertionError("Unknown source type for ${emulator.name}: ${source.type}")
            }
            source.assets.forEach { Regex(it.match) }
        }
    }

    @Test
    fun otherAppsAreListedOnceWithSomewhereToGetThem() {
        assertEquals(listOf("droiddeck", "gamenative", "gamehub", "clustertune"), catalog.apps.map { it.id })
        // An app's name is how its install is tracked, so none may share one with an emulator.
        val names = catalog.installable.map { it.name }
        for (item in catalog.apps) {
            assertEquals(item.id, 1, names.count { it == item.app.name })
            assertTrue(item.id, item.group in setOf("PC games", "Tools"))
            assertTrue(item.id, item.about.isNotBlank() && item.about.length <= 110)
            val source = item.app.source ?: throw AssertionError("${item.id} has no source")
            // Every one has a page to open, whether or not Loadout can also download it.
            assertTrue(item.id, source.url.startsWith("https://"))
            assertTrue(item.id, item.app.packages.isNotEmpty())
        }
        assertEquals(false, extra("gamehub").app.source?.downloadable)
        assertEquals("gamehub", catalog.appById("gamehub")?.id)
        assertEquals(null, catalog.appById("nes"))
    }

    @Test
    fun eachAppsReleaseFileIsTheOnePicked() {
        fun pick(id: String, vararg files: String): String? = GitHubReleases.pickAsset(
            files.map { ReleaseAsset(it, "https://example.com/$it") },
            extra(id).app.source?.assets.orEmpty(),
            sdk = 35,
        )?.name
        assertEquals("DroidDeck-0.7.11.apk", pick("droiddeck", "runtime-arm64.tar.zst", "DroidDeck-0.7.11.apk", "DroidDeck-0.7.11.apk.sha256"))
        // A release that is not the app itself offers nothing to install.
        assertEquals(null, pick("droiddeck", "gamescope-3.16.29-p6.tar.zst", "gamescope-debug.apk"))
        // The build for headsets is passed over, whichever is listed first.
        assertEquals("gamenative-v1.4.1.apk", pick("gamenative", "gamenative-v1.4.1-legacy-xr.apk", "gamenative-v1.4.1.apk"))
        assertEquals("ClusterTune-v1.5.0.apk", pick("clustertune", "ClusterTune-v1.5.0.apk", "ClusterTune-v1.5.0.apk.sha256"))
    }

    private fun extra(id: String) = catalog.appById(id) ?: throw AssertionError("No app $id")

    @Test
    fun knownDevicesMatchTheirProfiles() {
        assertEquals("ayn-thor", DeviceProfiles.match("AYN", "Thor", 2).first)
        assertEquals(2, DeviceProfiles.match("AYN", "Thor", 1).third)
        assertEquals("ayn-odin2-portal", DeviceProfiles.match("AYN", "Odin2 Portal", 1).first)
        assertEquals("ayn-odin3-portal", DeviceProfiles.match("AYN", "Odin 3 Portal", 1).first)
        assertEquals("generic-single", DeviceProfiles.match("Acme", "Pocket", 1).first)
        assertEquals("generic-dual", DeviceProfiles.match("Acme", "Flip", 2).first)
    }
}
