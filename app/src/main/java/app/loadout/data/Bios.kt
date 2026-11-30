package app.loadout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One BIOS file Loadout can recognise.
 *
 * name: where RetroArch expects it inside the BIOS folder, such as "dc/dc_boot.bin".
 * md5: fingerprints of known good copies.
 * loose: the contents differ from console to console, so the file name and size are enough.
 */
@Serializable
data class BiosFile(
    val name: String,
    val size: Long,
    val md5: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
    val loose: Boolean = false,
)

/**
 * The BIOS files of one system.
 *
 * need: required or optional. optionalWith: emulators that run without it.
 * mode: any (one file is enough) or all (every file is needed).
 * keepName: the emulator lists whatever is in its folder, so a file keeps its own name.
 * sniff: a way to recognise copies whose fingerprint is not listed. Only "ps2" exists.
 * standalone: emulator name to the folder that emulator reads its BIOS from.
 */
@Serializable
data class BiosSet(
    val system: String,
    val need: String = "optional",
    val mode: String = "any",
    val files: List<BiosFile> = emptyList(),
    val keepName: Boolean = false,
    val sniff: String = "",
    val standalone: Map<String, String> = emptyMap(),
    val optionalWith: List<String> = emptyList(),
    /** Keys or firmware the emulator takes in through its own menus. Loadout finds them and copies nothing. */
    val importOnly: Boolean = false,
    /** What the emulator needs, in words, shown when nothing was found. */
    val what: String = "",
    /** Regular expressions for file names that count, for files recognised by name alone. */
    val names: List<String> = emptyList(),
)

@Serializable
data class BiosCatalog(
    val version: Int,
    val sets: List<BiosSet> = emptyList(),
) {
    fun forSystem(id: String): BiosSet? = sets.firstOrNull { it.system == id }
}

object BiosList {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): BiosCatalog = json.decodeFromString(BiosCatalog.serializer(), text)
}
