package app.loadout

import app.loadout.data.BackupMaps
import app.loadout.data.BackupRoot
import app.loadout.data.BiosFile
import app.loadout.data.BiosSet
import app.loadout.data.Recipes
import app.loadout.install.AppMatcher
import app.loadout.storage.BackupItem
import app.loadout.storage.BackupKind
import app.loadout.storage.BackupPlanner
import app.loadout.storage.BackupSorter
import app.loadout.storage.BackupSource
import app.loadout.storage.Backups
import app.loadout.storage.DirectTree
import app.loadout.storage.FoundBios
import app.loadout.storage.RestorePlanner
import app.loadout.storage.RestoreStatus
import app.loadout.storage.RestoreTarget
import app.loadout.storage.SourceRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackupTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val map = BackupMaps.parse(File("src/main/assets/backup.json").readText())
    private val appFolder = "{{INTERNAL}}/Android/data/{{PKG}}/files"

    private fun write(root: File, path: String, text: String = path): File =
        File(root, path).also {
            it.parentFile?.mkdirs()
            it.writeText(text)
        }

    /** A source made of the emulator's bundled roots, with every placeholder pointing into one folder. */
    private fun source(emulator: String, home: File, extra: Map<String, String> = emptyMap()): BackupSource {
        val roots = map.rootsFor(emulator).mapNotNull { spec ->
            val path = spec.path.replace(appFolder, home.path).let { extra.entries.fold(it) { text, (key, value) -> text.replace(key, value) } }
            if (spec.find.isNotEmpty() || "{{" in path || !File(path).isDirectory) null else SourceRoot(path, spec.path, spec, DirectTree)
        }
        return BackupSource(emulator, roots, note = map.emulators[emulator]?.note.orEmpty())
    }

    private fun kinds(emulator: String, home: File, extra: Map<String, String> = emptyMap()): Map<String, BackupKind> =
        BackupPlanner.plan(listOf(source(emulator, home, extra)), map).groups
            .flatMap { group -> group.items.map { it.path to it.kind } }.toMap()

    @Test
    fun everyBundledRuleCompilesAndNamesARealEmulator() {
        val known = Recipes.parse(File("src/main/assets/recipes.json").readText()).systems
            .flatMap { listOf(it.emulator) + it.alternates }.map { AppMatcher.baseName(it.name) }.toSet()
        for ((name, entry) in map.emulators) {
            assertTrue("$name is not an emulator Loadout knows", name in known)
            assertTrue("$name has no folders", entry.roots.isNotEmpty())
            for (root in entry.roots) {
                assertTrue("$name: a folder needs a path or a marker", root.path.isNotEmpty() || root.find.isNotEmpty())
                assertTrue("$name: unknown kind ${root.kind}", root.kind.isEmpty() || BackupKind.of(root.kind) != null)
                root.rules?.let(::BackupSorter)
            }
        }
        BackupSorter(map.general)
        assertTrue(map.fallbackRoot.isNotEmpty())
    }

    @Test
    fun dolphinsFoldersAreSortedByWhatTheyHold() {
        val home = temp.newFolder("dolphin")
        write(home, "GC/USA/Card A/01-GZLE-gczelda.gci")
        write(home, "Wii/title/00010000/52534245/data/save.bin")
        write(home, "StateSaves/GZLE01.s01")
        write(home, "Config/Dolphin.ini")
        write(home, "GameSettings/GZLE01.ini")
        write(home, "Cache/shaders.bin")
        write(home, "Load/Textures/GZLE01/big.png")
        write(home, "notes.txt")
        val found = kinds("Dolphin", home)
        assertEquals(BackupKind.SAVES, found["GC/USA/Card A/01-GZLE-gczelda.gci"])
        assertEquals(BackupKind.SAVES, found["Wii/title/00010000/52534245/data/save.bin"])
        assertEquals(BackupKind.STATES, found["StateSaves/GZLE01.s01"])
        assertEquals(BackupKind.SETTINGS, found["Config/Dolphin.ini"])
        assertEquals(BackupKind.SETTINGS, found["GameSettings/GZLE01.ini"])
        assertEquals(BackupKind.OTHER, found["notes.txt"])
        // Folders the emulator rebuilds are never entered.
        assertFalse(found.keys.any { it.startsWith("Cache/") || it.startsWith("Load/") })
    }

    @Test
    fun edenKeepsItsProfileWithItsSavesAndLeavesInstalledGamesOut() {
        val home = temp.newFolder("eden")
        write(home, "nand/user/save/0000000000000000/ABCD/0100F2C0115B6000/game.sav")
        write(home, "nand/system/save/8000000000000010/su/avators/profiles.dat")
        write(home, "nand/user/Contents/registered/update.nca")
        write(home, "config/config.ini")
        write(home, "keys/prod.keys")
        val found = kinds("Eden", home)
        assertEquals(BackupKind.SAVES, found["nand/user/save/0000000000000000/ABCD/0100F2C0115B6000/game.sav"])
        assertEquals(BackupKind.SAVES, found["nand/system/save/8000000000000010/su/avators/profiles.dat"])
        assertEquals(BackupKind.SETTINGS, found["config/config.ini"])
        assertEquals(BackupKind.OTHER, found["nand/user/Contents/registered/update.nca"])
        assertEquals(BackupKind.OTHER, found["keys/prod.keys"])
    }

    @Test
    fun retroArchsFoldersAreTakenWhole() {
        val base = temp.newFolder("ra")
        val home = File(base, "app").apply { mkdirs() }
        write(home, "retroarch.cfg")
        write(home, "cores/snes9x.so")
        write(base, "saves/Snes9x/Zelda.srm")
        write(base, "states/Snes9x/Zelda.state")
        write(base, "states/Snes9x/Zelda.state.png")
        write(base, "RetroArch/config/Snes9x/Snes9x.opt")
        val extra = mapOf(
            "{{RETROARCH_SAVES}}" to File(base, "saves").path,
            "{{RETROARCH_STATES}}" to File(base, "states").path,
            "{{INTERNAL}}" to base.path,
        )
        val plan = BackupPlanner.plan(listOf(source("RetroArch", home, extra)), map)
        val byKind = plan.groups.associate { it.kind to it.items.map { item -> item.path }.sorted() }
        assertEquals(listOf("Snes9x/Zelda.srm"), byKind[BackupKind.SAVES])
        assertEquals(listOf("Snes9x/Zelda.state", "Snes9x/Zelda.state.png"), byKind[BackupKind.STATES])
        assertEquals(listOf("Snes9x/Snes9x.opt", "retroarch.cfg"), byKind[BackupKind.SETTINGS])
        // RetroArch's own folder only gives up its settings file; cores are not "other data".
        assertNull(byKind[BackupKind.OTHER])
    }

    @Test
    fun anUnknownEmulatorIsSortedByTheGeneralRules() {
        val home = temp.newFolder("unknown")
        write(home, "memcards/card1.mcd")
        write(home, "sstates/game.p2s")
        write(home, "saves/states/quick.state")
        write(home, "inis/emu.ini")
        write(home, "settings.json")
        write(home, "roms/list.json")
        File(home, "config").mkdirs()
        File(home, "config/huge.bin").writeBytes(ByteArray(6 * 1024 * 1024))
        val found = kinds("Joey64", home)
        assertEquals(BackupKind.SAVES, found["memcards/card1.mcd"])
        assertEquals(BackupKind.STATES, found["sstates/game.p2s"])
        assertEquals(BackupKind.STATES, found["saves/states/quick.state"])
        assertEquals(BackupKind.SETTINGS, found["inis/emu.ini"])
        assertEquals(BackupKind.SETTINGS, found["settings.json"])
        // Only a settings file at the top counts by its type, and settings files are small.
        assertEquals(BackupKind.OTHER, found["roms/list.json"])
        assertEquals(BackupKind.OTHER, found["config/huge.bin"])
    }

    @Test
    fun anEmulatorWithNothingFoundIsNamed() {
        val empty = temp.newFolder("empty")
        val plan = BackupPlanner.plan(listOf(source("WatermelonDS", empty), BackupSource("Flycast", emptyList(), locked = true)), map)
        assertTrue(plan.groups.isEmpty())
        assertEquals(listOf("WatermelonDS"), plan.nothing)
        assertEquals(listOf("Flycast"), plan.locked)
        assertTrue(plan.notes.single().contains("next to the games"))
    }

    @Test
    fun aBackupIsWrittenFoundAndRestoredOntoAnotherDevice() {
        val old = temp.newFolder("old")
        val oldDuck = File(old, "Android/data/duck/files").apply { mkdirs() }
        write(oldDuck, "memcards/shared_card_1.mcd", "forty hours of progress")
        write(oldDuck, "savestates/SCUS-94163_1.sav", "state")
        write(oldDuck, "settings.ini", "tuned")
        write(oldDuck, "gamesettings/SCUS-94163.ini", "per game")
        val root = SourceRoot(oldDuck.path, Backups.templated(oldDuck.path, old.path, "duck"), map.rootsFor("DuckStation").single(), DirectTree)
        assertEquals("{{INTERNAL}}/Android/data/{{PKG}}/files", root.template)
        val plan = BackupPlanner.plan(listOf(BackupSource("DuckStation", listOf(root))), map)
        val items = plan.groups.flatMap { it.items }
        assertEquals(4, items.size)
        // Leaving one emulator out of one kind takes only those files away.
        val settingsGroup = plan.groups.single { it.kind == BackupKind.SETTINGS }
        assertEquals(listOf("DuckStation"), settingsGroup.parts.map { it.name })
        assertEquals(2, settingsGroup.parts.single().files)
        assertEquals(2, BackupPlanner.chosen(plan.groups, emptySet(), setOf("settings/DuckStation")).size)
        assertEquals(3, BackupPlanner.chosen(plan.groups, setOf("saves"), emptySet()).size)

        val card = temp.newFolder("card")
        val dir = Backups.freshDir(card, "ayn-odin2-portal", "2026-11-30")
        val failed = BackupPlanner.run(items, dir, "AYN Odin 2 Portal", "ayn-odin2-portal", "2026-11-30")
        assertTrue(failed.isEmpty())
        assertEquals("forty hours of progress", File(dir, "DuckStation/saves/0/memcards/shared_card_1.mcd").readText())
        // The originals are untouched, and a second backup gets a folder of its own.
        assertEquals("tuned", File(oldDuck, "settings.ini").readText())
        assertEquals("ayn-odin2-portal 2026-11-30 (2)", Backups.freshDir(card, "ayn-odin2-portal", "2026-11-30").name)

        val backup = Backups.find(listOf(card)).single()
        assertEquals("AYN Odin 2 Portal", backup.manifest.device)
        assertEquals(4, backup.manifest.entries.sumOf { it.files })

        // The new device: the emulator has opened once and made a blank card and default settings.
        val new = temp.newFolder("new")
        val newDuck = File(new, "Android/data/duck.new/files").apply { mkdirs() }
        write(newDuck, "memcards/shared_card_1.mcd", "blank card, same length")
        write(newDuck, "settings.ini", "defaults")
        write(newDuck, "gamesettings/SCUS-94163.ini", "per game")
        val rows = RestorePlanner.plan(backup) { entry ->
            assertEquals("DuckStation", entry.emulator)
            RestoreTarget.At(entry.root.replace("{{INTERNAL}}", new.path).replace("{{PKG}}", "duck.new"), DirectTree)
        }
        val byKind = rows.associateBy { it.kind }
        val saves = byKind.getValue(BackupKind.SAVES)
        // The same length is not the same file: the contents are compared.
        assertEquals(RestoreStatus.READY, saves.status)
        assertEquals(1, saves.differing.size)
        assertEquals(1, byKind.getValue(BackupKind.STATES).fresh.size)
        val settings = byKind.getValue(BackupKind.SETTINGS)
        assertEquals(1, settings.differing.size)
        assertEquals(1, settings.same)
        assertEquals(1, RestorePlanner.count(rows, replace = false))
        assertEquals(3, RestorePlanner.count(rows, replace = true))

        // Without the user's say-so only missing files are added.
        assertTrue(RestorePlanner.apply(rows, replace = false).isEmpty())
        assertEquals("state", File(newDuck, "savestates/SCUS-94163_1.sav").readText())
        assertEquals("blank card, same length", File(newDuck, "memcards/shared_card_1.mcd").readText())
        assertEquals("defaults", File(newDuck, "settings.ini").readText())

        // With it, the device's own copy is kept beside the restored one.
        val again = RestorePlanner.plan(backup) { RestoreTarget.At(newDuck.path, DirectTree) }
        assertEquals(0, again.sumOf { it.fresh.size })
        assertTrue(RestorePlanner.apply(again, replace = true).isEmpty())
        assertEquals("forty hours of progress", File(newDuck, "memcards/shared_card_1.mcd").readText())
        assertEquals("blank card, same length", File(newDuck, "memcards/shared_card_1.mcd.loadout-backup").readText())
        assertEquals("tuned", File(newDuck, "settings.ini").readText())
        assertEquals("defaults", File(newDuck, "settings.ini.loadout-backup").readText())

        // Nothing is left to do, and Loadout's own set-aside files are not mistaken for saves.
        val after = RestorePlanner.plan(backup) { RestoreTarget.At(newDuck.path, DirectTree) }
        assertTrue(after.all { it.status == RestoreStatus.IN_PLACE })
        assertFalse(DirectTree.walk(newDuck.path, emptySet()).keys.any { it.endsWith(".loadout-backup") })
    }

    @Test
    fun rowsThatCannotBeReachedSayWhy() {
        val card = temp.newFolder("card2")
        val home = temp.newFolder("flycast")
        write(home, "data/vmu_save_A1.bin")
        write(home, "emu.cfg")
        val plan = BackupPlanner.plan(listOf(source("Flycast", home)), map)
        val dir = Backups.freshDir(card, "p", "2026-01-01")
        BackupPlanner.run(plan.groups.flatMap { it.items }, dir, "Device", "p", "2026-01-01")
        val backup = Backups.find(listOf(card)).single()
        fun statuses(target: RestoreTarget) = RestorePlanner.plan(backup) { target }.map { it.status }.toSet()
        assertEquals(setOf(RestoreStatus.NOT_INSTALLED), statuses(RestoreTarget.NotInstalled))
        assertEquals(setOf(RestoreStatus.NO_FOLDER), statuses(RestoreTarget.NoFolder))
        assertEquals(setOf(RestoreStatus.LOCKED), statuses(RestoreTarget.Locked))
        assertEquals(setOf(RestoreStatus.NO_VOLUME), statuses(RestoreTarget.NoVolume))
        assertEquals(0, RestorePlanner.count(RestorePlanner.plan(backup) { RestoreTarget.Locked }, replace = true))
    }

    @Test
    fun aCopyNeverLandsOnAnExistingFile() {
        val dir = temp.newFolder("copy")
        val from = write(dir, "a.sav", "new")
        val to = write(dir, "b.sav", "old")
        try {
            DirectTree.copy(from.path, to.path)
            throw AssertionError("The copy should have been refused.")
        } catch (_: java.io.IOException) {
            // Expected.
        }
        assertEquals("old", to.readText())
        assertFalse(File(dir, "b.sav.loadout-part").exists())
        // A second replacement keeps the first original, not the copy that replaced it.
        DirectTree.replace(from.path, to.path)
        from.writeText("newer")
        DirectTree.replace(from.path, to.path)
        assertEquals("newer", to.readText())
        assertEquals("old", File(dir, "b.sav.loadout-backup").readText())
    }

    @Test
    fun onlyBiosFilesThePlaceLacksAreAdded() {
        val card = temp.newFolder("sd")
        val internal = temp.newFolder("internal")
        val switch = BiosSet("switch", importOnly = true)
        val psx = BiosSet("psx", files = listOf(BiosFile("scph5501.bin", 4)))
        val found = listOf(
            FoundBios(write(card, "Bios/scph5501.bin", "bios"), psx, psx.files.single()),
            FoundBios(write(internal, "Download/SCPH5501.BIN", "bios"), psx, psx.files.single()),
            FoundBios(write(card, "New Setup/Firmware.21.0.1.zip"), switch, null),
            FoundBios(write(internal, "Download/prod.keys"), switch, null),
            FoundBios(write(internal, "Download/Firmware.23.0.1.zip"), switch, null),
            FoundBios(write(internal, "Loadout/Backup/old/BIOS/switch/title.keys"), switch, null),
            // An older copy with the same name does not stand in for the newer one.
            FoundBios(write(card, "New Setup/prod.keys", "old"), switch, null),
        )
        val toCard = BackupPlanner.bios(found, card)
        assertNotNull(toCard)
        assertEquals(listOf("switch/prod.keys", "switch/Firmware.23.0.1.zip"), toCard!!.items.map { it.path })
        assertEquals(listOf("prod.keys", "Firmware.23.0.1.zip"), toCard.emulators)
        // A BIOS file is picked by its own name, an emulator's files by the emulator.
        assertEquals(listOf("prod.keys", "Firmware.23.0.1.zip"), toCard.items.map { it.part })
        val fewer = BackupPlanner.chosen(listOf(toCard), emptySet(), setOf(BackupPlanner.partKey(BackupKind.BIOS, "prod.keys")))
        assertEquals(listOf("switch/Firmware.23.0.1.zip"), fewer.map { it.path })
        assertTrue(BackupPlanner.chosen(listOf(toCard), setOf("bios"), emptySet()).isEmpty())
        // Going the other way, the card's files are the ones the handheld lacks.
        val toHandheld = BackupPlanner.bios(found, internal)!!
        assertEquals(listOf("switch/Firmware.21.0.1.zip", "switch/prod.keys"), toHandheld.items.map { it.path })
        assertNull(BackupPlanner.bios(found.take(1), card))
    }

    @Test
    fun pathsAreRecordedWithoutTheDevicesOwnParts() {
        val internal = "/storage/emulated/0"
        assertEquals("{{INTERNAL}}/RetroArch/saves", Backups.templated("$internal/RetroArch/saves", internal, "com.retroarch.aarch64"))
        assertEquals(
            "{{INTERNAL}}/Android/data/{{PKG}}/files/PSP",
            Backups.templated("$internal/Android/data/org.ppsspp.ppsspp/files/PSP", internal, "org.ppsspp.ppsspp"),
        )
        // A folder on the card keeps its path, since the card moves with it.
        assertEquals("/storage/1234-ABCD/Azahar", Backups.templated("/storage/1234-ABCD/Azahar", internal, "org.azahar"))
        assertEquals("/storage/emulated/00/x", Backups.templated("/storage/emulated/00/x", internal, null))
    }

    @Test
    fun retroArchsOwnChoiceOfFolderIsRead() {
        val cfg = """
            savefile_directory = "/storage/1234-ABCD/saves/"
            savestate_directory = "default"
            video_driver = "vulkan"
        """.trimIndent()
        assertEquals("/storage/1234-ABCD/saves", Backups.retroArchDir(cfg, "savefile_directory", "/fallback"))
        // "default" means beside the games, where there is nothing of RetroArch's own to copy.
        assertNull(Backups.retroArchDir(cfg, "savestate_directory", "/fallback"))
        assertEquals("/fallback", Backups.retroArchDir(cfg, "screenshot_directory", "/fallback"))
        assertEquals("/fallback", Backups.retroArchDir(null, "savefile_directory", "/fallback"))
    }

    @Test
    fun anEmulatorsChosenFolderIsFoundByWhatIsInside() {
        val card = temp.newFolder("vol")
        write(card, "Emulation/Azahar/sdmc/Nintendo 3DS/0/0/title/00040000/0003/data/00000001/save.bin")
        write(card, "Loadout/Backup/x/sdmc/Nintendo 3DS/readme")
        write(card, "roms/n3ds/sdmc/Nintendo 3DS/readme")
        assertEquals(File(card, "Emulation/Azahar"), Backups.findMarked(listOf(card), "sdmc/Nintendo 3DS"))
        assertNull(Backups.findMarked(listOf(temp.newFolder("bare")), "sdmc/Nintendo 3DS"))
        val spec = map.rootsFor("Azahar").first { it.find.isNotEmpty() }
        val home = File(card, "Emulation/Azahar")
        write(home, "config/config.ini")
        write(home, "states/0003.01.cst")
        write(home, "sdmc/Nintendo 3DS/0/0/title/00040000/0003/content/game.app")
        val plan = BackupPlanner.plan(listOf(BackupSource("Azahar", listOf(SourceRoot(home.path, home.path, spec, DirectTree)))), map)
        val found = plan.groups.flatMap { g -> g.items.map { it.path to it.kind } }.toMap()
        assertEquals(BackupKind.SAVES, found["sdmc/Nintendo 3DS/0/0/title/00040000/0003/data/00000001/save.bin"])
        assertEquals(BackupKind.STATES, found["states/0003.01.cst"])
        assertEquals(BackupKind.SETTINGS, found["config/config.ini"])
        assertEquals(BackupKind.OTHER, found["sdmc/Nintendo 3DS/0/0/title/00040000/0003/content/game.app"])
        assertEquals("sdmc/Nintendo 3DS", plan.groups.first().items.first().find)

        // PPSSPP's marker finds the folder that holds "PSP"; the files are read from inside it.
        write(card, "Emulation/PSP/SYSTEM/ppsspp.ini")
        write(card, "Emulation/PSP/SAVEDATA/ULUS10041/DATA.BIN")
        write(card, "Emulation/PSP/PPSSPP_STATE/ULUS10041_1.00_0.ppst")
        val psp = map.rootsFor("PPSSPP").single { it.find.isNotEmpty() }
        val holder = Backups.findAllMarked(listOf(card), psp.find).single()
        assertEquals(File(card, "Emulation"), holder)
        val pspRoot = File(holder, psp.path)
        val pspPlan = BackupPlanner.plan(listOf(BackupSource("PPSSPP", listOf(SourceRoot(pspRoot.path, pspRoot.path, psp, DirectTree)))), map)
        assertEquals(
            mapOf(BackupKind.SAVES to "SAVEDATA/ULUS10041/DATA.BIN", BackupKind.STATES to "PPSSPP_STATE/ULUS10041_1.00_0.ppst", BackupKind.SETTINGS to "SYSTEM/ppsspp.ini"),
            pspPlan.groups.associate { it.kind to it.items.single().path },
        )
        assertEquals("PSP", pspPlan.groups.first().items.first().inside)
        assertEquals(BackupRoot(path = map.fallbackRoot), map.rootsFor("Some New Emulator").single())
    }

    @Test
    fun aFailedCopySaysWhichFileAndWhy() {
        // Android names the cause in brackets after its code.
        assertEquals(
            "Invalid argument",
            Backups.why(java.io.IOException("/storage/1234-ABCD/Loadout/Backup/x/a:b.sav.loadout-part: open failed: EINVAL (Invalid argument)")),
        )
        assertEquals("Permission denied", Backups.why(java.io.FileNotFoundException("/a/b: open failed: EACCES (Permission denied)")))
        assertEquals("Copying save.srm was cut short.", Backups.why(java.io.IOException("Copying save.srm was cut short.")))
        assertEquals("IllegalStateException", Backups.why(IllegalStateException()))

        assertEquals("a.sav, b.sav", Backups.names(listOf("/x/y/a.sav", "/x/b.sav")))
        assertEquals("1, 2, 3, 4 and 2 more", Backups.names(listOf("/a/1", "/a/2", "/a/3", "/a/4", "/a/5", "/a/6")))

        // The reasons are collected beside the list of files that failed.
        val dir = temp.newFolder("why")
        val missing = File(dir, "gone.sav").path
        val item = BackupItem("Dolphin", BackupKind.SAVES, "Dolphin/saves", "", "", "", missing, "gone.sav", 10, DirectTree)
        val reasons = HashMap<String, String>()
        val failed = BackupPlanner.run(listOf(item), File(dir, "out"), "Device", "p", "2026-01-01", reasons = reasons)
        assertEquals(listOf(missing), failed)
        assertTrue(reasons.getValue(missing).isNotBlank())
    }
}
