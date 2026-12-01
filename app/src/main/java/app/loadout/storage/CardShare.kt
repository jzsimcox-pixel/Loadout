package app.loadout.storage

/** One emulator's memory card folder. dir may not exist yet. */
class CardFolder(val emulator: String, val dir: String, val door: TreeDoor)

enum class CardStatus {
    /** The other app does not have this card yet. */
    COPY,

    /** The copy is there and identical. */
    SAME,

    /** A copy made earlier is there, and the card has changed since, or the copy has. */
    DIFFERS,
}

/** One card to put into another emulator's folder. door: the one that can write there. */
class CardCopy(
    val card: String,
    val fromEmulator: String,
    val toEmulator: String,
    val from: String,
    val to: String,
    val size: Long,
    val status: CardStatus,
    val door: TreeDoor,
)

/**
 * ARMSX2 and NetherSX2 are the same PS2 emulator underneath and read the same memory card
 * files. This puts a copy of each one's cards into the other's folder, under a name that
 * says where it came from, so either app can load a save made in the other from its second
 * slot. The apps' own cards are never touched. No Android code here.
 */
object CardShare {
    /** The emulators that read each other's cards. */
    val family = listOf("ARMSX2", "NetherSX2")

    const val FOLDER = "memcards"
    private val copied = Regex(" \\(from [^)]+\\)\\.ps2$", RegexOption.IGNORE_CASE)

    /** True for a card Loadout put there from another app, which is never copied on again. */
    fun isCopy(name: String): Boolean = copied.containsMatchIn(name)

    fun copyName(card: String, from: String): String = card.substring(0, card.length - 4) + " (from $from).ps2"

    /** The emulator's own card files, as name and size. A card kept as a folder is left out. */
    fun cards(folder: CardFolder): List<Pair<String, Long>> = try {
        folder.door.walk(folder.dir, emptySet())
            .filter { (path, _) -> '/' !in path && path.endsWith(".ps2", ignoreCase = true) && !isCopy(path) }
            .map { it.key to it.value }
            .sortedBy { it.first.lowercase() }
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Every card of each emulator, to go into every other emulator's folder. folders: one per
     * emulator, the place its cards are kept. Nothing is written.
     */
    fun plan(folders: List<CardFolder>): List<CardCopy> {
        val out = ArrayList<CardCopy>()
        for (source in folders) {
            for ((name, size) in cards(source)) {
                for (target in folders) {
                    if (target.emulator == source.emulator) continue
                    val from = "${source.dir}/$name"
                    val to = "${target.dir}/${copyName(name, source.emulator)}"
                    // Whichever side Android keeps closed has the door that can reach both.
                    val door = if (target.door !== DirectTree) target.door else source.door
                    val there = try {
                        target.door.size(to)
                    } catch (_: Exception) {
                        null
                    }
                    val status = when {
                        there == null -> CardStatus.COPY
                        there == size && runCatching { target.door.md5(to) == source.door.md5(from) }.getOrDefault(false) -> CardStatus.SAME
                        else -> CardStatus.DIFFERS
                    }
                    out += CardCopy(name, source.emulator, target.emulator, from, to, size, status, door)
                }
            }
        }
        return out
    }

    /**
     * Copies the cards that are missing. With replace, the earlier copies that differ are
     * brought up to date as well, each first kept beside itself. Returns the ones that failed.
     */
    fun apply(copies: List<CardCopy>, replace: Boolean): List<String> {
        val failed = ArrayList<String>()
        for (copy in copies) {
            try {
                when (copy.status) {
                    CardStatus.COPY -> copy.door.copy(copy.from, copy.to)
                    CardStatus.DIFFERS -> if (replace) copy.door.replace(copy.from, copy.to)
                    CardStatus.SAME -> {}
                }
            } catch (_: Exception) {
                failed += copy.to
            }
        }
        return failed
    }
}
