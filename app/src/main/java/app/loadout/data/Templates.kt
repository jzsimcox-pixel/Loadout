package app.loadout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One settings file Loadout can tune.
 *
 * template: the file inside assets/templates.
 * root: a folder the emulator creates itself. Loadout only writes when it already exists.
 * path: the settings file inside root.
 * mode: merge-cfg, merge-ini, merge-json or replace.
 * optional: when set, the file belongs to an extra the user has to choose, such as a shader.
 */
@Serializable
data class TemplateFile(
    val template: String,
    val root: String,
    val path: String,
    val mode: String,
    val optional: String = "",
)

/** A setting that holds an internal resolution. key is the setting's path; its last part is its name in the file. */
@Serializable
data class ResolutionKey(val file: String, val key: String)

/** A setting given a different value when an option is switched on. */
@Serializable
data class SettingValue(val file: String, val key: String, val value: String)

/**
 * hotkeys: settings the user chooses on a screen of their own (the hotkeys and the menu's
 *   style), which Emulator settings therefore leaves as they are.
 * shaderOn: the settings changed when the shader option is on.
 */
@Serializable
data class EmulatorTemplates(
    val files: List<TemplateFile> = emptyList(),
    val resolution: List<ResolutionKey> = emptyList(),
    val hotkeys: List<ResolutionKey> = emptyList(),
    val shaderOn: List<SettingValue> = emptyList(),
)

/**
 * profile: the device the settings were tuned on. emulators: keyed by emulator name,
 * without any "(core)" suffix.
 */
@Serializable
data class TemplateManifest(
    val version: Int,
    val profile: String = "",
    val profileName: String = "",
    /** The short side, in pixels, of the screen the settings were tuned on. */
    val tunedHeight: Int = 1080,
    val emulators: Map<String, EmulatorTemplates> = emptyMap(),
)

object Templates {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): TemplateManifest = json.decodeFromString(TemplateManifest.serializer(), text)
}
