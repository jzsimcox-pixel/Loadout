package app.loadout

import app.loadout.install.ApplyPlan
import app.loadout.install.BiosView
import app.loadout.install.EsdeView
import app.loadout.install.SettingsView
import app.loadout.install.QuietInstall
import app.loadout.install.WalkHookup
import app.loadout.storage.BackupEntry
import app.loadout.storage.BackupKind
import app.loadout.storage.BackupManifest
import app.loadout.storage.BiosRow
import app.loadout.storage.BiosStatus
import app.loadout.storage.EsdeRow
import app.loadout.storage.EsdeStatus
import app.loadout.storage.FoundBackup
import app.loadout.storage.RestoreRow
import app.loadout.storage.RestoreStatus
import app.loadout.storage.SettingsRow
import app.loadout.storage.SettingsStatus
import app.loadout.storage.SetupFile
import app.loadout.storage.StandaloneState
import app.loadout.storage.WalkStep
import app.loadout.storage.Walks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WalkTest {
    private fun backup(profile: String, savedOn: String, vararg entries: BackupEntry) =
        FoundBackup(File("/card/Loadout/Backup/$profile $savedOn"), BackupManifest(device = profile, profile = profile, savedOn = savedOn, entries = entries.toList()))

    private fun entry(emulator: String, kind: BackupKind, files: Int, bytes: Long) =
        BackupEntry(emulator = emulator, kind = kind.id, folder = "$emulator/${kind.id}", files = files, bytes = bytes)

    @Test
    fun theStepsRunInOrder() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6), WalkStep.entries.map { it.number })
        assertEquals(WalkStep.SETUP, WalkStep.PERMISSIONS.next)
        assertEquals(WalkStep.FINISH, WalkStep.FINISH.next)
        assertEquals(null, WalkStep.PERMISSIONS.previous)
        assertEquals(WalkStep.APPLY, WalkStep.FINISH.previous)
    }

    @Test
    fun aSetupIsPairedWithTheNewestBackupOfItsOwnDevice() {
        val setup = SetupFile(device = "AYN Odin 2 Portal", profile = "ayn-odin2-portal", savedOn = "2026-12-01", systems = listOf("nes"))
        // Backups come newest first.
        val backups = listOf(backup("ayn-thor", "2026-12-02"), backup("ayn-odin2-portal", "2026-12-01"), backup("ayn-odin2-portal", "2026-11-20"))
        assertEquals("2026-12-01", Walks.backupFor(setup, backups)?.manifest?.savedOn)
        assertEquals(null, Walks.backupFor(setup.copy(profile = "ayn-odin3-portal"), backups))
    }

    @Test
    fun aBackupIsSummedUpByKindWithoutItsBios() {
        val found = backup(
            "ayn-odin2-portal", "2026-12-01",
            entry("Dolphin", BackupKind.SAVES, 10, 1000),
            entry("RetroArch", BackupKind.SAVES, 5, 500),
            entry("RetroArch", BackupKind.SETTINGS, 3, 30),
            entry("Eden", BackupKind.BIOS, 2, 9000),
        )
        val kinds = Walks.kinds(found)
        assertEquals(listOf(BackupKind.SAVES, BackupKind.SETTINGS), kinds.map { it.kind })
        assertEquals(15, kinds[0].files)
        assertEquals(1500L, kinds[0].bytes)
    }

    @Test
    fun unwantedKindsAreLeftOutAndUnopenedEmulatorsAreNamedOnce() {
        val rows = listOf(
            RestoreRow("Dolphin", BackupKind.SAVES, RestoreStatus.READY),
            RestoreRow("Dolphin", BackupKind.STATES, RestoreStatus.READY),
            RestoreRow("Cemu", BackupKind.SAVES, RestoreStatus.NO_FOLDER),
            RestoreRow("Cemu", BackupKind.SETTINGS, RestoreStatus.NO_FOLDER),
            RestoreRow("Eden", BackupKind.SAVES, RestoreStatus.IN_PLACE),
        )
        val wanted = Walks.wanted(rows, setOf(BackupKind.STATES.id))
        assertEquals(4, wanted.size)
        assertFalse(wanted.any { it.kind == BackupKind.STATES })
        assertEquals(listOf("Cemu"), Walks.toOpen(wanted))
    }

    @Test
    fun timeIsSaidPlainlyAndAddsUpPerStep() {
        assertEquals("0 s", Walks.timeText(-5))
        assertEquals("42 s", Walks.timeText(42_900))
        assertEquals("3 min", Walks.timeText(180_000))
        assertEquals("9 min 40 s", Walks.timeText(580_000))
        var spent = Walks.addTime(emptyMap(), WalkStep.INSTALL, 60_000)
        spent = Walks.addTime(spent, WalkStep.INSTALL, 30_000)
        spent = Walks.addTime(spent, WalkStep.RESTORE, -10)
        assertEquals(mapOf(WalkStep.INSTALL to 90_000L, WalkStep.RESTORE to 0L), spent)
    }

    @Test
    fun thePlaceIsKeptAndReadBack() {
        assertEquals(WalkStep.RESTORE to "/card/Loadout/Backup/x", Walks.decode(Walks.encode(WalkStep.RESTORE, "/card/Loadout/Backup/x")))
        assertEquals(WalkStep.INSTALL to null, Walks.decode(Walks.encode(WalkStep.INSTALL, null)))
        // Nothing kept, or a finished walkthrough, is nothing to pick up.
        assertEquals(null, Walks.decode(null))
        assertEquals(null, Walks.decode(""))
        assertEquals(null, Walks.decode("NOT_A_STEP\n/x"))
    }

    private fun esdeRow(id: String, status: EsdeStatus, user: Boolean = false) =
        EsdeRow(systemId = id, title = id.uppercase(), emulator = "Dolphin", status = status, current = "", target = "Dolphin (Standalone)", file = null, replacesUserChoice = user)

    private fun biosRow(id: String, status: BiosStatus, required: Boolean = true) =
        BiosRow(systemId = id, title = id.uppercase(), status = status, required = required, found = 0, needed = 1, copies = emptyList(), emulator = "ARMSX2", standalone = StandaloneState.NONE)

    @Test
    fun applyingCountsOnlyWhatIsSwitchedOnAndLeavesTheUsersEsdeChoicesAlone() {
        val plan = ApplyPlan(
            esde = EsdeView.Ready(
                listOf(esdeRow("gc", EsdeStatus.CHANGE), esdeRow("wii", EsdeStatus.CHANGE, user = true), esdeRow("xbox", EsdeStatus.ADDABLE), esdeRow("nes", EsdeStatus.ALREADY)),
                currentTheme = null,
                themeOffer = "art-book-next-es-de",
            ),
            bios = BiosView.Ready(listOf(biosRow("ps2", BiosStatus.MISSING)), home = "/card/bios", homeExists = true, linked = false),
            settings = SettingsView.Ready(listOf(SettingsRow("Dolphin", SettingsStatus.MATCHES)), tunedOn = null, linked = false),
        )
        assertEquals(listOf("gc", "xbox"), plan.esdeRows.map { it.systemId })
        // Two systems and the theme; no BIOS file to copy and no settings file to change.
        assertEquals(3, plan.count(emptySet()))
        assertEquals(0, plan.count(setOf(WalkHookup.ESDE)))
    }

    @Test
    fun theLastScreenSaysWhatIsDoneAndWhatIsLeft() {
        val plan = ApplyPlan(
            esde = EsdeView.Ready(listOf(esdeRow("gc", EsdeStatus.ALREADY), esdeRow("wii", EsdeStatus.CHANGE, user = true)), currentTheme = null, themeOffer = null),
            bios = BiosView.Ready(
                listOf(biosRow("psx", BiosStatus.IN_PLACE), biosRow("ps2", BiosStatus.MISSING), biosRow("gba", BiosStatus.MISSING, required = false)),
                home = "/card/bios", homeExists = true, linked = false,
            ),
            settings = SettingsView.Ready(
                listOf(SettingsRow("Dolphin", SettingsStatus.MATCHES), SettingsRow("Cemu", SettingsStatus.NO_FOLDER)),
                tunedOn = null, linked = false,
            ),
        )
        val restore = listOf(
            RestoreRow("Dolphin", BackupKind.SAVES, RestoreStatus.IN_PLACE),
            RestoreRow("Cemu", BackupKind.SAVES, RestoreStatus.NO_FOLDER),
        )
        val outcome = WalkHookup.outcome(
            installed = listOf("Dolphin", "RetroArch"), missing = listOf("Eden"), restore = restore, plan = plan, fresh = listOf("RetroArch"),
        )
        assertTrue(outcome.done.contains("2 emulators installed"))
        assertTrue(outcome.done.any { it.startsWith("Saves and settings in place for Dolphin") })
        assertTrue(outcome.done.contains("BIOS files in place for 1 system"))
        assertTrue(outcome.needsYou.any { it.startsWith("Not installed: Eden") })
        assertTrue(outcome.needsYou.any { it.startsWith("Open once, then restore again: Cemu") })
        // Only a BIOS that is needed is worth chasing.
        assertTrue(outcome.needsYou.contains("BIOS not found for PS2."))
        assertTrue(outcome.needsYou.any { it.startsWith("ES-DE: check WII") })
        assertTrue(outcome.needsYou.any { it.startsWith("RetroArch:") })
        // The cores the setup uses are named, so only those are fetched.
        val named = WalkHookup.outcome(listOf("RetroArch"), emptyList(), null, null, fresh = listOf("RetroArch"), cores = listOf("Snes9x", "SwanStation"))
        assertTrue(named.needsYou.single().contains("get Snes9x, SwanStation."))
        // A RetroArch that was already on the device needs nothing, and ES-DE that is set up is not nagged about.
        val settled = WalkHookup.outcome(installed = listOf("Dolphin", "RetroArch"), missing = emptyList(), restore = restore, plan = plan)
        assertFalse(settled.needsYou.any { it.startsWith("RetroArch:") })
        assertFalse(settled.needsYou.any { it.contains("scans your games") })

        // With nothing restored and nothing read, it still says what was installed.
        val bare = WalkHookup.outcome(installed = listOf("Dolphin"), missing = emptyList(), restore = null, plan = null)
        assertEquals(listOf("1 emulator installed"), bare.done)
        assertEquals(emptyList<String>(), bare.needsYou)
    }

    @Test
    fun anInstallThroughWirelessDebuggingIsReadFromWhatAndroidPrints() {
        assertTrue(QuietInstall.succeeded("Performing Streamed Install\nSuccess\n"))
        assertFalse(QuietInstall.succeeded("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]"))
        assertFalse(QuietInstall.succeeded("cp: /storage/x.apk: No such file or directory"))
        assertFalse(QuietInstall.succeeded(""))
        assertEquals("INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match", QuietInstall.reason("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]"))
        assertEquals("cp: bad path", QuietInstall.reason("\ncp: bad path\n"))
        assertEquals("no answer", QuietInstall.reason(""))
        // Paths are quoted, and the staged copy is cleared away whether or not the install worked.
        val command = QuietInstall.command("/sdcard/Loadout/.install/a b.apk", "/data/local/tmp/x.apk") { "'$it'" }
        assertEquals("cp '/sdcard/Loadout/.install/a b.apk' '/data/local/tmp/x.apk' && pm install -r '/data/local/tmp/x.apk' 2>&1; rm -f '/data/local/tmp/x.apk'", command)
    }

    @Test
    fun theAppsTickedStartFromTheSetupPicked() {
        val known = listOf("droiddeck", "gamenative", "gamehub", "clustertune")
        val saved = SetupFile(device = "Old", profile = "old", savedOn = "2026-12-01", systems = listOf("nes"), apps = listOf("droiddeck", "gone"))
        // A saved setup brings its own apps, less any Loadout no longer knows.
        assertEquals(setOf("droiddeck"), Walks.apps(saved, setOf("clustertune"), known))
        // One saved before apps existed brings none, whatever is in Loadout now.
        assertEquals(emptySet<String>(), Walks.apps(saved.copy(apps = emptyList()), setOf("clustertune"), known))
        // With no saved setup, the ticks are what is in Loadout now.
        assertEquals(setOf("clustertune"), Walks.apps(null, setOf("clustertune"), known))
    }
}
