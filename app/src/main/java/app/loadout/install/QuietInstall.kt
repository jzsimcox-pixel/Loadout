package app.loadout.install

/**
 * Reading what Android prints after an install made through wireless debugging, where no
 * prompt is shown. No Android code here.
 */
object QuietInstall {
    /** The command that installs a file already copied to stagedPath, and clears it away after. */
    fun command(sharedPath: String, stagedPath: String, quote: (String) -> String): String =
        "cp ${quote(sharedPath)} ${quote(stagedPath)} && pm install -r ${quote(stagedPath)} 2>&1; rm -f ${quote(stagedPath)}"

    /** Android answers a finished install with the one word "Success". */
    fun succeeded(output: String): Boolean = output.lineSequence().any { it.trim() == "Success" }

    /** Why it failed, as Android names it, or the last thing it printed. */
    fun reason(output: String): String {
        val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val failure = lines.firstOrNull { it.startsWith("Failure") }
        val named = failure?.let { Regex("\\[([^\\]]+)]").find(it)?.groupValues?.get(1) }
        return (named ?: failure ?: lines.lastOrNull() ?: "no answer").take(120)
    }
}
