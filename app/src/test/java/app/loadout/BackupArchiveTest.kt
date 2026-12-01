package app.loadout

import app.loadout.storage.BackupArchive
import app.loadout.storage.BackupEntry
import app.loadout.storage.BackupManifest
import app.loadout.storage.Backups
import app.loadout.storage.FoundBackup
import app.loadout.storage.SetupFile
import app.loadout.storage.SetupFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun write(root: File, path: String, text: String): File =
        File(root, path).also {
            it.parentFile?.mkdirs()
            it.writeText(text)
        }

    /** A small finished backup on a volume, the way Back up leaves one. */
    private fun backupOn(volume: File, name: String = "ayn-odin2-portal 2026-12-01"): FoundBackup {
        val dir = File(volume, "${Backups.FOLDER}/$name")
        write(dir, "Dolphin/saves/GC/card.gci", "save one")
        write(dir, "RetroArch/settings/retroarch.cfg", "menu_driver = \"xmb\"\n")
        val manifest = BackupManifest(
            device = "AYN Odin 2 Portal", profile = "ayn-odin2-portal", savedOn = "2026-12-01",
            entries = listOf(
                BackupEntry("Dolphin", "saves", "Dolphin/saves", files = 1, bytes = 8),
                BackupEntry("RetroArch", "settings", "RetroArch/settings", files = 1, bytes = 21),
            ),
        )
        Backups.write(dir, manifest)
        return FoundBackup(dir, manifest)
    }

    @Test
    fun aBackupIsPackedReadAndUnpackedOnAnotherDevice() {
        val old = temp.newFolder("old")
        val backup = backupOn(old)
        val setup = SetupFiles.write(old, SetupFile(device = "AYN Odin 2 Portal", profile = "ayn-odin2-portal", savedOn = "2026-12-01", systems = listOf("gc")))

        val downloads = temp.newFolder("downloads")
        val zip = BackupArchive.export(backup, setup, File(downloads, BackupArchive.fileName(backup)))
        assertEquals("Loadout-backup-ayn-odin2-portal-2026-12-01.zip", zip.name)
        // Nothing half-written is left beside it.
        assertEquals(listOf(zip.name), downloads.list()!!.toList())

        // Another device finds the file by its name and reads what it holds without unpacking it.
        write(downloads, "holiday-photos.zip", "not a zip at all")
        write(downloads, "Loadout-backup-broken.zip", "not a zip either")
        val found = BackupArchive.find(listOf(downloads, downloads, File(downloads, "missing")))
        assertEquals(1, found.size)
        assertEquals("ayn-odin2-portal 2026-12-01", found[0].folder)
        assertEquals("AYN Odin 2 Portal", found[0].manifest.device)
        assertEquals(2, found[0].files)
        assertEquals(29L, found[0].bytes)

        val fresh = temp.newFolder("new")
        val result = BackupArchive.unpack(found[0], fresh)
        assertEquals(emptyList<String>(), result.failed)
        assertEquals("save one", File(result.dir, "Dolphin/saves/GC/card.gci").readText())
        // It is now an ordinary backup, and the setup came with it.
        val there = Backups.find(listOf(fresh))
        assertEquals(listOf("ayn-odin2-portal 2026-12-01"), there.map { it.dir.name })
        assertEquals(2, there[0].manifest.entries.size)
        assertEquals(listOf("gc"), SetupFiles.find(listOf(fresh)).single().second.systems)

        // Unpacking again never writes over the first, and a setup already there is kept.
        SetupFiles.fileFor(fresh, "ayn-odin2-portal").writeText("{}")
        assertEquals("ayn-odin2-portal 2026-12-01 (2)", BackupArchive.unpack(found[0], fresh).dir.name)
        assertEquals("{}", SetupFiles.fileFor(fresh, "ayn-odin2-portal").readText())
    }

    @Test
    fun aNameThatWouldClimbOutOfTheBackupIsNeverWritten() {
        val downloads = temp.newFolder("downloads")
        val zip = File(downloads, "Loadout-backup-odd.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            fun add(name: String, text: String) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
            add("b/manifest.json", "{\"device\":\"D\",\"profile\":\"p\",\"savedOn\":\"2026-01-01\"}")
            add("b/ok.sav", "fine")
            add("b/../../escaped.txt", "out")
            add("elsewhere/other.txt", "ignored")
        }
        val found = BackupArchive.read(zip)!!
        val volume = temp.newFolder("volume")
        val result = BackupArchive.unpack(found, volume)
        assertEquals(listOf("../../escaped.txt"), result.failed)
        assertEquals("fine", File(result.dir, "ok.sav").readText())
        assertFalse(File(volume, "Loadout/escaped.txt").exists())
        assertFalse(File(volume, "escaped.txt").exists())
        assertFalse(File(result.dir.parentFile, "elsewhere").exists())
        // A zip with no backup in it is not one of Loadout's.
        ZipOutputStream(File(downloads, "Loadout-backup-empty.zip").outputStream()).use { it.putNextEntry(ZipEntry("readme.txt")); it.closeEntry() }
        assertNull(BackupArchive.read(File(downloads, "Loadout-backup-empty.zip")))
    }

    @Test
    fun aBackupIsCopiedToAnotherPlaceAndOnlyLoadoutsOwnAreDeleted() {
        val card = temp.newFolder("card")
        val handheld = temp.newFolder("handheld")
        val backup = backupOn(card)

        val copy = BackupArchive.copy(backup, handheld)
        assertEquals(emptyList<String>(), copy.failed)
        assertEquals("menu_driver = \"xmb\"\n", File(copy.dir, "RetroArch/settings/retroarch.cfg").readText())
        assertNotNull(Backups.find(listOf(handheld)).singleOrNull())
        // The first one is still where it was.
        assertTrue(File(backup.dir, "Dolphin/saves/GC/card.gci").isFile)

        assertTrue(BackupArchive.delete(backup))
        assertFalse(backup.dir.exists())
        assertTrue(File(card, Backups.FOLDER).isDirectory)

        // A folder that only looks like a backup, somewhere else, is refused.
        val games = write(card, "roms/gc/manifest.json", "{}").parentFile!!
        assertFalse(BackupArchive.delete(FoundBackup(games, backup.manifest)))
        assertTrue(games.isDirectory)
        // So is a folder in the right place that has no manifest.
        val bare = File(card, "${Backups.FOLDER}/not-finished").also { it.mkdirs() }
        assertFalse(BackupArchive.delete(FoundBackup(bare, backup.manifest)))
        assertTrue(bare.isDirectory)

        // A zip is only deleted when it carries Loadout's name.
        val downloads = temp.newFolder("downloads")
        val zipped = BackupArchive.read(BackupArchive.export(backupOn(card, "again"), null, File(downloads, "Loadout-backup-again.zip")))!!
        val renamed = File(downloads, "my-saves.zip")
        zipped.file.copyTo(renamed)
        assertFalse(BackupArchive.delete(BackupArchive.read(renamed)!!))
        assertTrue(renamed.isFile)
        assertTrue(BackupArchive.delete(zipped))
        assertFalse(zipped.file.exists())
    }
}
