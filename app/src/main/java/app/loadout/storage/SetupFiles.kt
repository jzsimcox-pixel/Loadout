package app.loadout.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A setup saved for another device to pick up: which systems are in it, which emulator each
 * one uses, and the options chosen. It names the device it came from and nothing else about
 * its owner. Games, saves and settings files are not part of it.
 */
@Serializable
data class SetupFile(
    val version: Int = 1,
    val device: String,
    val profile: String,
    val savedOn: String,
    val systems: List<String>,
    val emulators: Map<String, String> = emptyMap(),
    /** The other apps in the setup, by id: PC game launchers and tools. */
    val apps: List<String> = emptyList(),
    val options: Map<String, String> = emptyMap(),
)

/** Reads and writes saved setups in a "Loadout" folder, one file per device they came from. */
object SetupFiles {
    private const val FOLDER = "Loadout"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun fileFor(root: File, profile: String): File =
        File(File(root, FOLDER), "setup-${profile.replace(Regex("[^A-Za-z0-9._-]"), "_")}.json")

    /** Writes the setup under root, replacing only this same device's earlier file. */
    fun write(root: File, setup: SetupFile): File {
        val file = fileFor(root, setup.profile)
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(SetupFile.serializer(), setup) + "\n")
        return file
    }

    /** Every readable setup under these roots, newest first. A damaged file is skipped. */
    fun find(roots: List<File>): List<Pair<File, SetupFile>> =
        roots.flatMap { root ->
            File(root, FOLDER).listFiles().orEmpty()
                .filter { it.isFile && it.name.startsWith("setup-") && it.name.endsWith(".json") }
        }.mapNotNull { file ->
            try {
                file to json.decodeFromString(SetupFile.serializer(), file.readText())
            } catch (_: Exception) {
                null
            }
        }.sortedByDescending { it.second.savedOn }

    /**
     * One setup for each device, the newest. The same device's setup can sit on the card and
     * on the handheld at once, and is only worth offering once. found comes newest first.
     */
    fun perDevice(found: List<Pair<File, SetupFile>>): List<Pair<File, SetupFile>> =
        found.sortedByDescending { it.second.savedOn }.distinctBy { it.second.profile }
}
