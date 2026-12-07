package app.loadout.debug

/** The pairing code as it is tapped in on Loadout's keypad, one key at a time. */
object PairKeys {
    const val LENGTH = 6

    /** The key that takes the last digit back. */
    const val DELETE = -1

    /** What has been typed after one more key. A digit past the sixth, or an unknown key, changes nothing. */
    fun press(typed: String, key: Int): String = when {
        key == DELETE -> typed.dropLast(1)
        key in 0..9 && typed.length < LENGTH -> typed + key
        else -> typed
    }

    /** The code as shown beside the keys, with a dot for each digit still to come. */
    fun shown(typed: String): String = typed.padEnd(LENGTH, '·').chunked(3).joinToString(" ")

    fun complete(typed: String): Boolean = typed.length == LENGTH
}
