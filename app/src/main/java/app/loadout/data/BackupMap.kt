package app.loadout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Regular expressions that sort an emulator's files into kinds. Each is matched against a
 * file's path inside its folder, written with forward slashes, ignoring letter case.
 */
@Serializable
data class BackupRules(
    val states: List<String> = emptyList(),
    val saves: List<String> = emptyList(),
    val settings: List<String> = emptyList(),
)

/**
 * One folder an emulator keeps its files in.
 *
 * path: the folder, with {{NAME}} placeholders.
 * find: a path that only exists inside this emulator's folder. A folder near the top of
 *   internal storage or the card that holds it is taken to be the emulator's, for emulators
 *   that let the user choose where their folder goes. path is then the folder to use inside
 *   the one that was found, or empty for the found folder itself.
 * kind: when set, every file in the folder is of this kind.
 * rules: how to sort the folder's files. Without them, the general rules are used.
 * alsoGeneral: use the general rules as well, for files the folder's own rules do not name.
 * rest: files no rule names are offered as "other data". False leaves them out altogether.
 */
@Serializable
data class BackupRoot(
    val path: String = "",
    val find: String = "",
    val kind: String = "",
    val rules: BackupRules? = null,
    val alsoGeneral: Boolean = false,
    val rest: Boolean = true,
)

/** note: something worth telling the user about how this emulator keeps its saves. */
@Serializable
data class EmulatorBackup(
    val roots: List<BackupRoot> = emptyList(),
    val note: String = "",
)

/**
 * Where each emulator keeps its saves, save states and settings.
 *
 * skip: folder names never entered, because the emulator rebuilds what is in them.
 * general: the rules for an emulator that has no entry of its own.
 * fallbackRoot: the folder used for such an emulator.
 * emulators: keyed by emulator name, without any "(core)" suffix.
 */
@Serializable
data class BackupMap(
    val version: Int,
    val skip: List<String> = emptyList(),
    val general: BackupRules = BackupRules(),
    val fallbackRoot: String = "",
    val emulators: Map<String, EmulatorBackup> = emptyMap(),
) {
    fun rootsFor(emulator: String): List<BackupRoot> =
        emulators[emulator]?.roots ?: listOf(BackupRoot(path = fallbackRoot))
}

object BackupMaps {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): BackupMap = json.decodeFromString(BackupMap.serializer(), text)
}
