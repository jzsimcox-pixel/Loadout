package app.loadout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Picks one download out of a release that offers several.
 * match: text (a regular expression) the file name must contain.
 * minSdk: only use this rule on devices at or above this Android API level.
 */
@Serializable
data class AssetRule(
    val match: String,
    val minSdk: Int = 0,
)

/**
 * Where an emulator comes from.
 * type "github": Loadout downloads the APK from the latest release of repo on GitHub.
 * type "gitea": the same, from a Gitea or Forgejo server at host.
 * type "direct": the project publishes its APK on its own site. Either apk is the file's fixed
 *   address, or find is a regular expression whose first match on the page at url is the file.
 *   When tags names a GitHub project, apk holds {tag} and is filled in with that project's
 *   newest tag matching tagMatch, for a site that will not let an app read its download page.
 * type "page": Loadout cannot download it itself and opens url, the official download page.
 * url may also be set on the other types, as a page to fall back to when a download fails.
 */
@Serializable
data class Source(
    val type: String,
    val repo: String = "",
    val host: String = "",
    val url: String = "",
    val assets: List<AssetRule> = emptyList(),
    val find: String = "",
    val apk: String = "",
    val tags: String = "",
    val tagMatch: String = "",
) {
    val downloadable: Boolean
        get() = when (type) {
            "github" -> repo.isNotBlank()
            "gitea" -> repo.isNotBlank() && host.isNotBlank()
            "direct" -> apk.isNotBlank() || (url.isNotBlank() && find.isNotBlank())
            else -> false
        }
}

/**
 * How to describe an emulator to ES-DE when ES-DE's own list does not include it.
 * label: the name ES-DE shows. find: the name used in %EMULATOR_...% and in find rules.
 * command: the launch command. packageId and activity: what ES-DE starts.
 */
@Serializable
data class EsdeSpec(
    val label: String,
    val find: String,
    val command: String,
    val packageId: String,
    val activity: String,
)

@Serializable
data class Emulator(
    val name: String,
    /** Null means Loadout cannot install this emulator yet. */
    val source: Source? = null,
    /** Other names the installed app may show under, such as a paid edition. */
    val appNames: List<String> = emptyList(),
    /** Names of ES-DE's own entries that already launch this emulator, such as a fork answering to the original's entry. */
    val esdeNames: List<String> = emptyList(),
    /** Android package names this emulator is known to use, checked before app names. */
    val packages: List<String> = emptyList(),
    /** "self" means the app updates itself, so Loadout installs it once and then leaves updates to it. */
    val updates: String = "loadout",
    val esde: EsdeSpec? = null,
)

/**
 * One system Loadout can set up.
 *
 * folders: names ES-DE uses for this system's ROM folder, most common first.
 * extensions: lower-case file types counted as games.
 * kind: cart, disc, handheld or dual. Only used to pick an icon.
 * support: full, install-first or experimental.
 * folderGames: games are stored as one folder each, so folders count as games.
 */
@Serializable
data class SystemRecipe(
    val id: String,
    val code: String,
    val name: String,
    val kind: String,
    val folders: List<String>,
    val extensions: List<String>,
    val emulator: Emulator,
    val alternates: List<Emulator> = emptyList(),
    val support: String = "full",
    val dualScreen: Boolean = false,
    val folderGames: Boolean = false,
)

/**
 * An app Loadout can install that is not the emulator of one of the systems, such as a PC game
 * launcher or a tuning tool.
 *
 * group: the heading it is listed under. about: one line on what it does.
 * needs: what to know before using it, shown on its own page.
 */
@Serializable
data class ExtraApp(
    val id: String,
    val group: String,
    val about: String,
    val needs: String = "",
    val app: Emulator,
)

/** An ES-DE theme Loadout can download. sizeMb is approximate and only shown to the user. */
@Serializable
data class ThemeOption(
    val name: String,
    val repo: String,
    val sizeMb: Int = 0,
)

@Serializable
data class Catalog(
    val version: Int,
    val systems: List<SystemRecipe>,
    val themes: List<ThemeOption> = emptyList(),
    val apps: List<ExtraApp> = emptyList(),
) {
    fun byId(id: String): SystemRecipe? = systems.firstOrNull { it.id == id }

    fun appById(id: String): ExtraApp? = apps.firstOrNull { it.id == id }

    /** Everything Loadout knows how to install: each system's emulators, then the other apps. */
    val installable: List<Emulator>
        get() = systems.flatMap { listOf(it.emulator) + it.alternates } + apps.map { it.app }
}

object Recipes {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): Catalog = json.decodeFromString(Catalog.serializer(), text)
}
