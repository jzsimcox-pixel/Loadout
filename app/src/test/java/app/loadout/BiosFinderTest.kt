package app.loadout

import app.loadout.data.BiosCatalog
import app.loadout.data.BiosFile
import app.loadout.data.BiosList
import app.loadout.data.BiosSet
import app.loadout.data.Recipes
import app.loadout.storage.BiosDoor
import app.loadout.storage.BiosPick
import app.loadout.storage.BiosPlanner
import app.loadout.storage.BiosScanner
import app.loadout.storage.BiosStatus
import app.loadout.storage.StandaloneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class BiosFinderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(seed: Int, size: Int) = ByteArray(size) { ((it * 31 + seed) % 251).toByte() }

    private fun md5(data: ByteArray) =
        MessageDigest.getInstance("MD5").digest(data).joinToString("") { "%02x".format(it) }

    private fun entry(name: String, seed: Int, size: Int = 512, loose: Boolean = false) =
        BiosFile(name, size.toLong(), listOf(md5(bytes(seed, size))), loose = loose)

    private val appBios = "{{INTERNAL}}/Android/data/{{PKG}}/files/bios"

    // Stand-ins for real BIOS files: the planner only cares about names, sizes and fingerprints.
    private val catalog = BiosCatalog(
        1,
        listOf(
            BiosSet("psx", "required", "any", listOf(entry("us.bin", 1), entry("jp.bin", 2)), standalone = mapOf("Duck" to appBios)),
            BiosSet("nds", "optional", "all", listOf(entry("bios7.bin", 3), entry("bios9.bin", 4), entry("firmware.bin", 5, 700, loose = true))),
            BiosSet("dreamcast", "optional", "any", listOf(entry("dc/dc_boot.bin", 6))),
            BiosSet("ps2", "required", "any", emptyList(), keepName = true, sniff = "ps2"),
            BiosSet("saturn", "required", "any", listOf(entry("saturn.bin", 7)), optionalWith = listOf("Yaba")),
            BiosSet(
                "switch", "required", "any", importOnly = true, what = "prod.keys and a firmware zip",
                names = listOf("(?i)^prod\\.keys$", "(?i)firmware.*\\.zip$"),
            ),
        ),
    )

    private fun put(path: String, data: ByteArray): File =
        File(temp.root, path).also {
            it.parentFile?.mkdirs()
            it.writeBytes(data)
        }

    private fun pick(system: String, emulator: String = "RetroArch", dir: String? = null, choose: Boolean = false) =
        BiosPick(system, system, emulator, dir, choose)

    private fun scan() = BiosScanner.scan(listOf(temp.root), catalog)

    /** Stands in for the wireless debugging connection: folders and file sizes held in memory. */
    private class FakeDoor(val dirs: Set<String>, val files: MutableMap<String, Long> = HashMap()) : BiosDoor {
        override fun isDir(path: String) = path in dirs
        override fun size(path: String) = files[path]
        override fun list(dir: String) =
            files.filterKeys { it.substringBeforeLast('/') == dir }.mapKeys { it.key.substringAfterLast('/') }
        override fun copy(source: File, target: String) {
            files[target] = source.length()
        }
    }

    @Test
    fun recognisesByContentsWhateverTheFileIsCalled() {
        put("stuff/renamed.rom", bytes(1, 512))
        put("stuff/us.bin", bytes(99, 512))
        put("stuff/notes.txt", "hello".toByteArray())
        val found = scan()
        assertEquals(listOf("renamed.rom"), found.map { it.file.name })
        assertEquals("us.bin", found.single().entry?.name)
    }

    @Test
    fun looseFilesMatchByNameAndSizeOnly() {
        put("BIOS/firmware.bin", bytes(50, 700))
        put("BIOS/other.bin", bytes(51, 700))
        put("BIOS/Firmware.BIN.bak", bytes(52, 700))
        assertEquals(listOf("firmware.bin"), scan().map { it.file.name })
    }

    @Test
    fun romFoldersAreOnlySearchedForABiosFolder() {
        put("ROMs/psx/us.bin", bytes(1, 512))
        put("ROMs/bios/jp.bin", bytes(2, 512))
        put(".hidden/us.bin", bytes(1, 512))
        put("Android/data/x/us.bin", bytes(1, 512))
        assertEquals(listOf("jp.bin"), scan().map { it.file.name })
    }

    @Test
    fun ps2IsRecognisedByItsContents() {
        val data = ByteArray(4 * 1024 * 1024)
        "RESET\u0000ROMDIR\u0000EXTINFO\u0000ROMVER".toByteArray().copyInto(data, 0x2000)
        put("BIOS/my-ps2.bin", data)
        put("BIOS/blank.bin", ByteArray(4 * 1024 * 1024))
        val found = scan()
        assertEquals(listOf("my-ps2.bin"), found.map { it.file.name })
        assertEquals("ps2", found.single().set.system)
    }

    @Test
    fun homeIsTheFolderHoldingTheMostFiles() {
        put("BIOS/us.bin", bytes(1, 512))
        put("BIOS/dc/dc_boot.bin", bytes(6, 512))
        put("Download/jp.bin", bytes(2, 512))
        val fallback = File(temp.root, "elsewhere")
        assertEquals(File(temp.root, "BIOS"), BiosPlanner.home(scan(), fallback))
        assertEquals(fallback, BiosPlanner.home(emptyList(), fallback))
    }

    @Test
    fun filesInTheRightPlaceAreLeftAndOthersAreCopied() {
        put("BIOS/us.bin", bytes(1, 512))
        put("Download/japan-bios.bin", bytes(2, 512))
        put("BIOS/dc_boot.bin", bytes(6, 512))
        val found = scan()
        val home = BiosPlanner.home(found, File(temp.root, "x"))
        val rows = BiosPlanner.plan(listOf(pick("psx"), pick("dreamcast"), pick("saturn")), catalog, found, home)

        val psx = rows[0]
        assertEquals(BiosStatus.COPY, psx.status)
        assertEquals(2, psx.found)
        assertEquals(listOf(File(home, "jp.bin").path), psx.copies.map { it.target })
        // A Dreamcast BIOS at the top of the folder is copied into the "dc" folder RetroArch reads.
        assertEquals(listOf(File(home, "dc/dc_boot.bin").path), rows[1].copies.map { it.target })
        assertEquals(BiosStatus.MISSING, rows[2].status)
        assertTrue(rows[2].required)

        assertTrue(BiosPlanner.apply(rows).isEmpty())
        assertTrue(File(temp.root, "Download/japan-bios.bin").isFile)
        assertTrue(File(temp.root, "BIOS/dc_boot.bin").isFile)
        val after = scan()
        val again = BiosPlanner.plan(listOf(pick("psx"), pick("dreamcast")), catalog, after, BiosPlanner.home(after, home))
        assertEquals(listOf(BiosStatus.IN_PLACE, BiosStatus.IN_PLACE), again.map { it.status })
        assertTrue(again.all { it.copies.isEmpty() })
    }

    @Test
    fun nothingIsReplaced() {
        put("BIOS/us.bin", bytes(1, 512))
        put("Download/x.bin", bytes(2, 512))
        val taken = put("BIOS/jp.bin", "someone else's file".toByteArray())
        val found = scan()
        val home = File(temp.root, "BIOS")
        val row = BiosPlanner.plan(listOf(pick("psx")), catalog, found, home).single()
        assertTrue(row.copies.isEmpty())
        assertEquals(1, row.skipped)
        assertEquals("someone else's file", taken.readText())
    }

    @Test
    fun aSetThatNeedsEveryFileSaysWhenSomeAreMissing() {
        put("BIOS/bios7.bin", bytes(3, 512))
        put("BIOS/bios9.bin", bytes(4, 512))
        val home = File(temp.root, "BIOS")
        val partial = BiosPlanner.plan(listOf(pick("nds")), catalog, scan(), home).single()
        assertEquals(BiosStatus.PARTIAL, partial.status)
        assertEquals(2, partial.found)
        assertEquals(3, partial.needed)
        assertFalse(partial.required)

        put("BIOS/firmware.bin", bytes(60, 700))
        assertEquals(BiosStatus.IN_PLACE, BiosPlanner.plan(listOf(pick("nds")), catalog, scan(), home).single().status)
    }

    @Test
    fun optionalWithMakesARequiredBiosOptional() {
        val home = File(temp.root, "BIOS")
        val rows = BiosPlanner.plan(listOf(pick("saturn", "Yaba", choose = true)), catalog, emptyList(), home)
        assertFalse(rows.single().required)
        assertTrue(rows.single().ownFolder)
        // A core can be named in full, so one RetroArch core may need the BIOS while another does not.
        val core = BiosPick("saturn", "saturn", "RetroArch", null, fullName = "RetroArch (Easy)")
        val easy = catalog.copy(sets = catalog.sets.map { if (it.system == "saturn") it.copy(optionalWith = listOf("RetroArch (Easy)")) else it })
        assertFalse(BiosPlanner.plan(listOf(core), easy, emptyList(), home).single().required)
        assertTrue(BiosPlanner.plan(listOf(core.copy(fullName = "RetroArch (Strict)")), easy, emptyList(), home).single().required)
    }

    @Test
    fun aStandaloneEmulatorsFolderIsFilledThroughTheConnection() {
        put("BIOS/us.bin", bytes(1, 512))
        val home = File(temp.root, "BIOS")
        val dir = "/storage/emulated/0/Android/data/com.duck/files/bios"
        val picks = listOf(pick("psx", "Duck", dir))
        val found = scan()

        val locked = BiosPlanner.plan(picks, catalog, found, home).single()
        assertEquals(StandaloneState.LOCKED, locked.standalone)
        assertEquals(BiosStatus.IN_PLACE, locked.status)

        val unopened = FakeDoor(emptySet())
        assertEquals(StandaloneState.NO_FOLDER, BiosPlanner.plan(picks, catalog, found, home, unopened).single().standalone)

        val door = FakeDoor(setOf("/storage/emulated/0/Android/data/com.duck/files"))
        val row = BiosPlanner.plan(picks, catalog, found, home, door).single()
        assertEquals(StandaloneState.COPY, row.standalone)
        assertEquals(listOf("$dir/us.bin"), row.copies.map { it.target })
        assertEquals("Duck", row.copies.single().label)
        assertTrue(BiosPlanner.apply(listOf(row)).isEmpty())
        assertEquals(512L, door.files["$dir/us.bin"])

        val placed = BiosPlanner.plan(picks, catalog, found, home, door).single()
        assertEquals(StandaloneState.PLACED, placed.standalone)
        assertTrue(placed.copies.isEmpty())
    }

    @Test
    fun anEmulatorThatNeedsOneBiosGetsOnlyTheBestOne() {
        put("BIOS/jp.bin", bytes(2, 512))
        put("BIOS/us.bin", bytes(1, 512))
        val home = File(temp.root, "BIOS")
        val dir = "/storage/emulated/0/Android/data/com.duck/files/bios"
        val picks = listOf(pick("psx", "Duck", dir))
        val found = scan()

        val empty = FakeDoor(setOf("/storage/emulated/0/Android/data/com.duck/files"))
        val row = BiosPlanner.plan(picks, catalog, found, home, empty).single()
        assertEquals(2, row.found)
        assertEquals(listOf("$dir/us.bin"), row.copies.map { it.target })

        // A BIOS already there under any name means the emulator is left as it is.
        val stocked = FakeDoor(
            setOf("/storage/emulated/0/Android/data/com.duck/files"),
            hashMapOf("$dir/My Own Bios.bin" to 512L, "$dir/readme.txt" to 40L),
        )
        val kept = BiosPlanner.plan(picks, catalog, found, home, stocked).single()
        assertTrue(kept.copies.isEmpty())
        assertEquals(StandaloneState.PLACED, kept.standalone)
        assertEquals(listOf("My Own Bios.bin"), kept.inEmulator)
    }

    @Test
    fun keysAndFirmwareAreFoundByNameAndNeverCopied() {
        put("BIOS/us.bin", bytes(1, 512))
        put("Switch stuff/Prod.keys", "a = 1".toByteArray())
        put("Switch stuff/Firmware 19.0.1.zip", ByteArray(64))
        put("Switch stuff/my prod.keys.txt", "x".toByteArray())
        val found = scan()
        val home = BiosPlanner.home(found, File(temp.root, "x"))
        // Two files beside an emulator don't outvote the one real BIOS folder.
        assertEquals(File(temp.root, "BIOS"), home)

        val row = BiosPlanner.plan(listOf(pick("switch", "Eden", choose = true)), catalog, found, home).single()
        assertTrue(row.importOnly)
        assertEquals(BiosStatus.IN_PLACE, row.status)
        assertEquals(2, row.found)
        assertTrue(row.copies.isEmpty())
        assertEquals(
            listOf("Switch stuff/Prod.keys", "Switch stuff/Firmware 19.0.1.zip").map { File(temp.root, it).path },
            row.locations,
        )

        val none = BiosPlanner.plan(listOf(pick("switch", "Eden", choose = true)), catalog, emptyList(), home).single()
        assertEquals(BiosStatus.MISSING, none.status)
        assertTrue(none.required)
        assertEquals("prod.keys and a firmware zip", none.what)
    }

    @Test
    fun theBundledListCoversSystemsLoadoutKnows() {
        val bundled = BiosList.parse(File("src/main/assets/bios.json").readText())
        val systems = Recipes.parse(File("src/main/assets/recipes.json").readText())
        assertTrue(bundled.sets.size >= 10)
        for (set in bundled.sets) {
            assertTrue(set.system, systems.byId(set.system) != null)
            assertTrue(set.system, set.mode == "any" || set.mode == "all")
            assertTrue(set.system, set.need == "required" || set.need == "optional")
            assertTrue(set.system, set.files.isNotEmpty() || set.names.isNotEmpty())
            set.names.forEach { Regex(it) }
            assertEquals(set.system, set.importOnly, set.what.isNotBlank())
            for (file in set.files) {
                assertTrue(file.name, file.size > 0)
                assertTrue(file.name, file.md5.all { it.matches(Regex("[0-9a-f]{32}")) })
            }
            // Every emulator named here has to be one a recipe offers for that system.
            val recipe = systems.byId(set.system)!!
            val names = (listOf(recipe.emulator) + recipe.alternates).flatMap { listOf(it.name, it.name.substringBefore(" (")) }
            for (name in set.standalone.keys + set.optionalWith) assertTrue("$name for ${set.system}", name in names)
        }
        assertEquals("490f666e1afb15b7362b406ed1cea246", bundled.forSystem("psx")!!.files.first().md5.single())
        // The PS2 list starts with a retail American BIOS, the one an emulator is given first.
        assertTrue(bundled.forSystem("ps2")!!.files.first().name.matches(Regex("ps2-\\d{4}a-\\d{8}\\.bin")))
    }
}
