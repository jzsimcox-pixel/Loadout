package app.loadout.storage

/** A RetroArch core the setup launches games with. systems: the systems that use it, by short code. */
data class CoreNeed(val file: String, val label: String, val systems: List<String>)

/**
 * RetroArch cores: which ones a setup needs, where they are downloaded from, and the commands
 * that put them into RetroArch.
 *
 * RetroArch keeps its cores in a folder no other app can write to. It does ship a screen, meant
 * for developers, that copies a core file in from elsewhere and then starts RetroArch with it.
 * Loadout starts that screen once for each core over the wireless debugging connection, waits
 * for RetroArch to appear, which is the sign the copy finished, and closes RetroArch again.
 */
object Cores {
    /** The screen of RetroArch that copies a core into its own folder. */
    const val SIDELOAD = "com.retroarch.browser.debug.CoreSideloadActivity"

    /** What RetroArch shows once the copy is done. */
    private const val RUNNING = "RetroActivityFuture"

    private const val HOST = "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/"
    private val fileName = Regex("^[A-Za-z0-9_+-]+_libretro_android\\.so$")
    private val inCommand = Regex("%EXTRA_LIBRETRO%=([A-Za-z0-9_+-]+_libretro_android\\.so)")

    /** The core file an ES-DE launch command names, or null when it launches something else. */
    fun fileIn(command: String): String? = inCommand.find(command)?.groupValues?.get(1)

    fun isCoreFile(name: String): Boolean = fileName.matches(name)

    /** Where libretro publishes the core, as a zip holding the one file. */
    fun url(file: String): String = "$HOST$file.zip"

    /** The cores as one list, each with every system that uses it. */
    fun merge(needs: List<CoreNeed>): List<CoreNeed> =
        needs.groupBy { it.file }.map { (file, same) ->
            CoreNeed(file, same.first().label, same.flatMap { it.systems }.distinct())
        }

    private fun quote(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    /**
     * The commands that install the cores, for the shell that wireless debugging gives.
     *
     * staged: where each downloaded core is now. folder: a folder RetroArch can read, which the
     * cores are copied to first and cleared from afterwards. back: the screen to return to.
     * Prints "core:1:name" for each core RetroArch took and "core:0:name" for each it did not.
     */
    fun script(pkg: String, staged: List<String>, folder: String, back: String): String {
        val screen = quote("$pkg/$SIDELOAD")
        val lines = mutableListOf("mkdir -p ${quote(folder)}")
        for (path in staged) {
            val name = path.substringAfterLast('/')
            val target = quote("$folder/$name")
            lines += "cp -f ${quote(path)} $target"
            lines += "am start -n $screen --es LIBRETRO $target >/dev/null 2>&1"
            // RetroArch coming to the front means it has finished copying the core.
            lines += "i=0; ok=0; while [ \$i -lt 60 ]; do " +
                "if dumpsys activity activities 2>/dev/null | grep ResumedActivity | grep -q $RUNNING; then ok=1; break; fi; " +
                "sleep 0.25; i=\$((i+1)); done"
            lines += "echo ${quote("core:")}\$ok${quote(":$name")}"
            lines += "am force-stop ${quote(pkg)}; sleep 0.3"
            lines += "rm -f $target"
        }
        lines += "rmdir ${quote(folder)} 2>/dev/null"
        lines += "am start -n ${quote(back)} --activity-single-top --activity-reorder-to-front >/dev/null 2>&1"
        return lines.joinToString("\n")
    }

    /** Which cores the script says RetroArch took, by file name. */
    fun results(output: String): Map<String, Boolean> =
        Regex("core:([01]):(\\S+)").findAll(output).associate { it.groupValues[2] to (it.groupValues[1] == "1") }

    /**
     * One line saying how it went. refused: the cores RetroArch did not take.
     * missed: the ones that could not be downloaded. Both by name.
     */
    fun summary(done: Int, refused: List<String>, missed: List<String>): String {
        val parts = mutableListOf<String>()
        if (done > 0) parts += "Installed ${if (done == 1) "1 core" else "$done cores"}."
        if (refused.isNotEmpty()) {
            parts += "RetroArch didn't take ${refused.joinToString(", ")}. Open RetroArch once, close it, then try again."
        }
        if (missed.isNotEmpty()) parts += "Couldn't download ${missed.joinToString(", ")}."
        return if (parts.isEmpty()) "There were no cores to install." else parts.joinToString(" ")
    }
}
