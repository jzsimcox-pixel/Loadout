package app.loadout

import app.loadout.storage.CardFolder
import app.loadout.storage.CardShare
import app.loadout.storage.CardStatus
import app.loadout.storage.DirectTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CardShareTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun write(root: File, path: String, text: String): File =
        File(root, path).also {
            it.parentFile?.mkdirs()
            it.writeText(text)
        }

    @Test
    fun eachAppGetsTheOthersCardsAndItsOwnAreLeftAlone() {
        val arm = temp.newFolder("armsx2")
        val nether = temp.newFolder("nethersx2")
        write(arm, "memcards/Mcd001.ps2", "saves made in ARMSX2")
        write(arm, "memcards/Mcd002.ps2", "empty card")
        write(nether, "memcards/Mcd001.ps2", "saves made in NetherSX2")
        // Not cards: a note, and a card kept as a folder.
        write(nether, "memcards/readme.txt", "x")
        write(nether, "memcards/Folder.ps2/BASLUS-1/icon.sys", "x")
        val folders = listOf(
            CardFolder("ARMSX2", File(arm, "memcards").path, DirectTree),
            CardFolder("NetherSX2", File(nether, "memcards").path, DirectTree),
        )

        val plan = CardShare.plan(folders)
        assertEquals(
            listOf("Mcd001.ps2 ARMSX2>NetherSX2", "Mcd002.ps2 ARMSX2>NetherSX2", "Mcd001.ps2 NetherSX2>ARMSX2"),
            plan.map { "${it.card} ${it.fromEmulator}>${it.toEmulator}" },
        )
        assertTrue(plan.all { it.status == CardStatus.COPY })

        assertEquals(emptyList<String>(), CardShare.apply(plan, replace = false))
        assertEquals("saves made in NetherSX2", File(arm, "memcards/Mcd001 (from NetherSX2).ps2").readText())
        assertEquals("saves made in ARMSX2", File(nether, "memcards/Mcd001 (from ARMSX2).ps2").readText())
        assertEquals("saves made in ARMSX2", File(arm, "memcards/Mcd001.ps2").readText())
        assertEquals("saves made in NetherSX2", File(nether, "memcards/Mcd001.ps2").readText())

        // Asked again, there is nothing to do, and a copy is never copied back as if it were a card.
        val again = CardShare.plan(folders)
        assertEquals(3, again.size)
        assertTrue(again.all { it.status == CardStatus.SAME })
        assertTrue(CardShare.isCopy("Mcd001 (from ARMSX2).ps2"))
        assertFalse(CardShare.isCopy("Mcd001.ps2"))
    }

    @Test
    fun aCopyThatHasFallenBehindIsOnlyReplacedWhenAskedAndIsKeptFirst() {
        val arm = temp.newFolder("armsx2")
        val nether = temp.newFolder("nethersx2")
        val card = write(arm, "memcards/Mcd001.ps2", "week one")
        File(nether, "memcards").mkdirs()
        val folders = listOf(
            CardFolder("ARMSX2", File(arm, "memcards").path, DirectTree),
            CardFolder("NetherSX2", File(nether, "memcards").path, DirectTree),
        )
        CardShare.apply(CardShare.plan(folders), replace = false)
        val copy = File(nether, "memcards/Mcd001 (from ARMSX2).ps2")

        card.writeText("week two")
        val later = CardShare.plan(folders)
        assertEquals(listOf(CardStatus.DIFFERS), later.map { it.status })
        // Without being asked, the earlier copy stays as it is.
        CardShare.apply(later, replace = false)
        assertEquals("week one", copy.readText())

        CardShare.apply(later, replace = true)
        assertEquals("week two", copy.readText())
        assertEquals("week one", File(copy.path + ".loadout-backup").readText())
        assertEquals("week two", card.readText())
    }

    @Test
    fun anAppWithNoCardFolderYetStillReceivesAndSendsNothing() {
        val arm = temp.newFolder("armsx2")
        val nether = temp.newFolder("nethersx2")
        write(arm, "memcards/Mcd001.ps2", "saves")
        val folders = listOf(
            CardFolder("ARMSX2", File(arm, "memcards").path, DirectTree),
            CardFolder("NetherSX2", File(nether, "memcards").path, DirectTree),
        )
        val plan = CardShare.plan(folders)
        assertEquals(1, plan.size)
        assertEquals(emptyList<String>(), CardShare.apply(plan, replace = false))
        assertTrue(File(nether, "memcards/Mcd001 (from ARMSX2).ps2").isFile)
        assertEquals("Mcd001 (from ARMSX2).ps2", CardShare.copyName("Mcd001.ps2", "ARMSX2"))
    }
}
