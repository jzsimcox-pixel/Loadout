package app.loadout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One overlay Loadout offers: a picture RetroArch draws around the game. path is where it
 * sits inside RetroArch's overlays folder, which RetroArch downloads for itself. scene is the
 * kind of game its picture in the app was made with.
 * settings: other RetroArch settings the overlay needs to sit right, and settingsNote: the
 * line that tells the user so.
 */
@Serializable
data class OverlayOption(
    val id: String,
    val title: String,
    val group: String,
    val path: String,
    val scene: String = "",
    val note: String = "",
    val settings: Map<String, String> = emptyMap(),
    val settingsNote: String = "",
)

@Serializable
data class OverlayCatalog(
    val version: Int,
    val overlays: List<OverlayOption> = emptyList(),
) {
    fun byId(id: String): OverlayOption? = overlays.firstOrNull { it.id == id }
}

object OverlayList {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): OverlayCatalog = json.decodeFromString(OverlayCatalog.serializer(), text)
}
