package app.loadout

import app.loadout.debug.LinkChecks
import app.loadout.debug.LinkStep
import app.loadout.debug.LinkSteps
import app.loadout.debug.PairKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkStepsTest {
    private val fresh = LinkChecks(
        developer = false, wifi = false, wireless = false, notifications = false, paired = false, connected = false,
    )

    @Test
    fun aNewDeviceWalksThroughEveryStepInOrder() {
        var checks = fresh
        assertEquals(LinkStep.NOTIFICATIONS, LinkSteps.next(checks))
        checks = checks.copy(notifications = true)
        assertEquals(LinkStep.DEVELOPER, LinkSteps.next(checks))
        checks = checks.copy(developer = true)
        assertEquals(LinkStep.WIFI, LinkSteps.next(checks))
        checks = checks.copy(wifi = true)
        assertEquals(LinkStep.WIRELESS, LinkSteps.next(checks))
        checks = checks.copy(wireless = true)
        assertEquals(LinkStep.PAIR, LinkSteps.next(checks))
        checks = checks.copy(paired = true)
        assertEquals(LinkStep.CONNECT, LinkSteps.next(checks))
        checks = checks.copy(connected = true)
        assertEquals(LinkStep.DONE, LinkSteps.next(checks))
    }

    @Test
    fun afterARebootOnlyWirelessDebuggingIsLeft() {
        val checks = fresh.copy(developer = true, wifi = true, notifications = true, paired = true)
        assertEquals(LinkStep.WIRELESS, LinkSteps.next(checks))
    }

    @Test
    fun theStepsAreDeclaredInTheOrderTheyAreMet() {
        assertEquals(
            listOf(
                LinkStep.NOTIFICATIONS, LinkStep.DEVELOPER, LinkStep.WIFI, LinkStep.WIRELESS,
                LinkStep.PAIR, LinkStep.CONNECT, LinkStep.DONE,
            ),
            LinkStep.values().toList(),
        )
    }

    @Test
    fun whenAndroidWontSayIfWirelessDebuggingIsOnTheGuideMovesOn() {
        val checks = fresh.copy(developer = true, wifi = true, wireless = null, notifications = true)
        assertEquals(LinkStep.PAIR, LinkSteps.next(checks))
    }

    @Test
    fun aPairedDeviceDoesNotNeedNotifications() {
        val checks = fresh.copy(developer = true, wifi = true, wireless = true, paired = true)
        assertEquals(LinkStep.CONNECT, LinkSteps.next(checks))
    }

    @Test
    fun aSearchThatFindsNothingSaysWhatToTryNext() {
        // Android took the switch back: the network has to be approved, which only the user can do.
        assertTrue("Always allow" in LinkSteps.notFound(wireless = false, restarted = true))
        // Loadout already switched it off and on, so the user isn't told to do the same again.
        val restarted = LinkSteps.notFound(wireless = true, restarted = true)
        assertTrue("Wi-Fi off and on" in restarted)
        assertTrue("off and on again, then try again" !in restarted)
        // Without the right to flip the switch, that is the user's first thing to try.
        assertTrue("switch Wireless debugging off and on again" in LinkSteps.notFound(wireless = null, restarted = false))
    }

    @Test
    fun theKeypadBuildsTheCodeOneKeyAtATime() {
        var typed = ""
        for (key in listOf(9, 4, 3)) typed = PairKeys.press(typed, key)
        assertEquals("943", typed)
        assertEquals("943 ···", PairKeys.shown(typed))
        // Delete takes one digit back, and does nothing to an empty code.
        assertEquals("94", PairKeys.press(typed, PairKeys.DELETE))
        assertEquals("", PairKeys.press("", PairKeys.DELETE))
        for (key in listOf(3, 8, 4)) typed = PairKeys.press(typed, key)
        assertTrue(PairKeys.complete(typed))
        assertEquals("943 384", PairKeys.shown(typed))
        // A seventh digit, or a key that is not one, is ignored.
        assertEquals(typed, PairKeys.press(typed, 5))
        assertEquals("94", PairKeys.press("94", 12))
        assertEquals("··· ···", PairKeys.shown(""))
    }
}
