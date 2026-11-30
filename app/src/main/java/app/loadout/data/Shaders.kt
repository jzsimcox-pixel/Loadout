package app.loadout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One shader Loadout offers, out of the hundreds RetroArch can download.
 *
 * path: its preset inside RetroArch's "shaders_slang" folder.
 * look: which of Loadout's drawings illustrates it (crt, crt-curved, lcd, dmg, pocket, scanlines, sharp).
 * params: settings of the shader given a value other than its own default.
 * coreOptions: a core's own options that have to change for the shader to look right, by the
 * name of the core's settings folder, and coreNote: the line that tells the user so.
 */
@Serializable
data class ShaderOption(
    val id: String,
    val title: String,
    val group: String,
    val path: String,
    val look: String,
    val note: String = "",
    val params: Map<String, String> = emptyMap(),
    val coreOptions: Map<String, Map<String, String>> = emptyMap(),
    val coreNote: String = "",
)

/** cores: the name of each core's settings folder, and the systems it plays, in words. */
@Serializable
data class ShaderCatalog(
    val version: Int,
    val shaders: List<ShaderOption> = emptyList(),
    val cores: Map<String, String> = emptyMap(),
) {
    fun byId(id: String): ShaderOption? = shaders.firstOrNull { it.id == id }
}

object ShaderList {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): ShaderCatalog = json.decodeFromString(ShaderCatalog.serializer(), text)
}
