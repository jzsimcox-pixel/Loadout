package app.loadout

import app.loadout.data.Emulator
import app.loadout.install.UpdateRow
import app.loadout.install.UpdateStatus
import app.loadout.install.UpdateTallies
import app.loadout.install.UpdateTally
import app.loadout.install.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateWatchTest {
    private fun row(name: String, status: UpdateStatus) = UpdateRow(Emulator(name), name, "1.0", status)

    @Test
    fun onlyEmulatorsWithANewerReleaseAreCounted() {
        val rows = listOf(
            row("Dolphin", UpdateStatus.AVAILABLE),
            row("Cemu", UpdateStatus.UNCHECKED),
            row("Azahar", UpdateStatus.AVAILABLE),
            row("RetroArch", UpdateStatus.ELSEWHERE),
            row("Eden", UpdateStatus.CURRENT),
            row("Flycast", UpdateStatus.FAILED),
        )
        assertEquals(listOf("Azahar", "Dolphin"), UpdateTallies.available(rows))
    }

    @Test
    fun aReleaseIsNamedByItsVersion() {
        assertEquals("v1.3.0", Updates.releaseName("v1.3.0"))
        assertEquals("1.22.2", Updates.releaseName("https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_aarch64.apk"))
        assertEquals("2609b", Updates.releaseName("https://dl.dolphin-emu.org/releases/2609b/dolphin-2609b.apk"))
        // An address with no version in it, or a file that only has a fingerprint, has no name to show.
        assertEquals(null, Updates.releaseName("https://example.org/downloads/latest/app.apk"))
        assertEquals(null, Updates.releaseName("Tue, 01 Dec 2026 08:00:00 GMT", fingerprinted = true))
    }

    @Test
    fun anInstalledVersionIsMatchedToItsRelease() {
        assertTrue(Updates.sameVersion("1.22.2_GIT", "1.22.2"))
        assertTrue(Updates.sameVersion("1.3.0", "v1.3.0"))
        assertTrue(Updates.sameVersion("2609b", "2609b"))
        assertTrue(Updates.sameVersion("0.8.0", "0.8.0"))
        // A longer number is a different version, and so is a later point release.
        assertFalse(Updates.sameVersion("1.7.40", "1.7.4"))
        assertFalse(Updates.sameVersion("1.7.4.1", "1.7.4"))
        assertFalse(Updates.sameVersion("2609b", "2609"))
        assertFalse(Updates.sameVersion("1.0", "0.5.2"))
        // A release named in words says nothing about a version number.
        assertFalse(Updates.sameVersion("latest", "latest"))
    }

    @Test
    fun whatWasFoundIsKeptAndReadBack() {
        val tally = UpdateTally(listOf("Azahar", "Dolphin"), 1_796_000_000_000)
        assertEquals(tally, UpdateTallies.decode(UpdateTallies.encode(tally)))
        // Nothing waiting is still an answer, with its time.
        val none = UpdateTally(emptyList(), 5)
        assertEquals(none, UpdateTallies.decode(UpdateTallies.encode(none)))
        assertEquals(0, none.count)
        assertEquals(null, UpdateTallies.decode(null))
        assertEquals(null, UpdateTallies.decode("not a time\nDolphin"))
    }

    @Test
    fun aRecentLookIsNotRepeated() {
        val hour = 60 * 60 * 1000L
        val tally = UpdateTally(emptyList(), 100 * hour)
        assertTrue(UpdateTallies.isFresh(tally, 100 * hour + 5 * hour))
        assertFalse(UpdateTallies.isFresh(tally, 100 * hour + 7 * hour))
        // A clock that went backwards, or no look at all, means look again.
        assertFalse(UpdateTallies.isFresh(tally, 99 * hour))
        assertFalse(UpdateTallies.isFresh(null, 100 * hour))
    }

    @Test
    fun theSameUpdateIsOnlyAnnouncedOnce() {
        assertTrue(UpdateTallies.worthTelling(listOf("Dolphin"), emptyList()))
        assertFalse(UpdateTallies.worthTelling(listOf("Dolphin"), listOf("Dolphin")))
        // One more joining it is news; one being installed is not.
        assertTrue(UpdateTallies.worthTelling(listOf("Azahar", "Dolphin"), listOf("Dolphin")))
        assertFalse(UpdateTallies.worthTelling(listOf("Dolphin"), listOf("Azahar", "Dolphin")))
        assertFalse(UpdateTallies.worthTelling(emptyList(), listOf("Dolphin")))
        assertEquals("1 emulator update is out", UpdateTallies.title(listOf("Dolphin")))
        assertEquals("2 emulator updates are out", UpdateTallies.title(listOf("Azahar", "Dolphin")))
    }
}
