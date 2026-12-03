package app.loadout.storage

/** The steps of setting up a new device, in the order they are done. */
enum class WalkStep(val title: String) {
    PERMISSIONS("Get connected"),
    SETUP("Choose a setup"),
    INSTALL("Install"),
    RESTORE("Restore"),
    APPLY("Apply settings"),
    FINISH("Finish"),
    ;

    val number: Int get() = ordinal + 1
    val next: WalkStep get() = entries.getOrElse(ordinal + 1) { FINISH }
    val previous: WalkStep? get() = entries.getOrNull(ordinal - 1)
}

/** One kind of file a backup holds, for the user to bring over or leave. */
class WalkKind(val kind: BackupKind, val files: Int, val bytes: Long)

/** The parts of the walkthrough that need no Android, so they can be tested. */
object Walks {
    /**
     * The apps ticked for a setup before the user changes anything: the ones the saved setup
     * names, or the ones in Loadout now when no saved setup is used. known: every app's id.
     */
    fun apps(setup: SetupFile?, current: Set<String>, known: List<String>): Set<String> =
        (setup?.apps?.toSet() ?: current).filter { it in known }.toSet()

    /** The newest backup made on the device a setup was saved on. backups come newest first. */
    fun backupFor(setup: SetupFile, backups: List<FoundBackup>): FoundBackup? =
        backups.firstOrNull { it.manifest.profile == setup.profile }

    /** What a backup holds of each kind. BIOS files are left to the BIOS step, which finds them itself. */
    fun kinds(backup: FoundBackup): List<WalkKind> =
        BackupKind.entries.filter { it != BackupKind.BIOS }.mapNotNull { kind ->
            val entries = backup.manifest.entries.filter { it.kind == kind.id }
            if (entries.isEmpty()) null else WalkKind(kind, entries.sumOf { it.files }, entries.sumOf { it.bytes })
        }

    /** The rows of the kinds the user is bringing over. */
    fun wanted(rows: List<RestoreRow>, offKinds: Set<String>): List<RestoreRow> = rows.filter { it.kind.id !in offKinds }

    /** The emulators that have to be opened once before anything can be copied into them. */
    fun toOpen(rows: List<RestoreRow>): List<String> =
        rows.filter { it.status == RestoreStatus.NO_FOLDER }.map { it.emulator }.distinct()

    /** How long something took, as a person would say it. */
    fun timeText(ms: Long): String {
        val seconds = (ms / 1000).coerceAtLeast(0)
        return when {
            seconds < 60 -> "$seconds s"
            seconds % 60 == 0L -> "${seconds / 60} min"
            else -> "${seconds / 60} min ${seconds % 60} s"
        }
    }

    /** Adds time spent on a step to what it has taken so far. */
    fun addTime(spent: Map<WalkStep, Long>, step: WalkStep, ms: Long): Map<WalkStep, Long> =
        spent + (step to (spent[step] ?: 0L) + ms.coerceAtLeast(0))

    /** Where the walkthrough was left, kept so it can be picked up again: the step and the backup's folder. */
    fun encode(step: WalkStep, backupDir: String?): String = step.name + "\n" + backupDir.orEmpty()

    fun decode(text: String?): Pair<WalkStep, String?>? {
        val lines = text?.split("\n") ?: return null
        val step = WalkStep.entries.firstOrNull { it.name == lines.firstOrNull() } ?: return null
        return step to lines.getOrNull(1)?.takeIf { it.isNotBlank() }
    }
}
