package app.loadout.install

import app.loadout.data.AssetRule
import app.loadout.data.Source
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
)

@Serializable
data class Release(
    @SerialName("tag_name") val tag: String,
    val prerelease: Boolean = false,
    val assets: List<ReleaseAsset> = emptyList(),
    val name: String? = null,
    val body: String? = null,
)

object GitHubReleases {
    private val json = Json { ignoreUnknownKeys = true }

    /** Address of the "latest release" description. GitHub and Gitea answer in the same shape. */
    fun latestUrl(source: Source): String =
        if (source.type == "gitea") {
            "https://${source.host}/api/v1/repos/${source.repo}/releases/latest"
        } else {
            "https://api.github.com/repos/${source.repo}/releases/latest"
        }

    fun parse(text: String): Release = json.decodeFromString(Release.serializer(), text)

    /** Address of a project's newest releases, newest first. */
    fun listUrl(repo: String, count: Int): String = "https://api.github.com/repos/$repo/releases?per_page=$count"

    fun parseList(text: String): List<Release> =
        json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Release.serializer()), text)

    /**
     * Chooses which APK to download.
     *
     * With rules: the first rule this device qualifies for that matches a file wins.
     * Without rules: the only APK, or failing that one built for 64-bit ARM.
     */
    fun pickAsset(assets: List<ReleaseAsset>, rules: List<AssetRule>, sdk: Int): ReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        if (rules.isNotEmpty()) {
            for (rule in rules) {
                if (sdk < rule.minSdk) continue
                val pattern = Regex(rule.match, RegexOption.IGNORE_CASE)
                apks.firstOrNull { pattern.containsMatchIn(it.name) }?.let { return it }
            }
            return null
        }
        if (apks.size == 1) return apks.first()
        val arm64 = Regex("arm64|aarch64|armv8", RegexOption.IGNORE_CASE)
        return apks.firstOrNull { arm64.containsMatchIn(it.name) } ?: apks.first()
    }
}

/** Finds the APK of an emulator that is published on its project's own site. */
object DirectSource {
    /**
     * Returns the file's address. fetchPage is only called when the address has to be read
     * off the download page, where the newest build is listed first.
     */
    fun resolve(source: Source, fetchPage: (String) -> String): String {
        if (source.tags.isNotBlank()) {
            val wanted = Regex(source.tagMatch.ifBlank { ".+" })
            // Release names such as 2609b sort in the order they were published.
            val newest = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").findAll(fetchPage(tagsUrl(source.tags)))
                .map { it.groupValues[1] }.filter { wanted.matches(it) }.maxOrNull()
                ?: throw IllegalStateException("${source.tags} lists no release Loadout recognises.")
            return source.apk.replace("{tag}", newest)
        }
        if (source.apk.isNotBlank()) return source.apk
        val match = Regex(source.find).find(fetchPage(source.url))?.value
            ?: throw IllegalStateException("The official download page no longer lists an Android file Loadout recognises.")
        return java.net.URL(java.net.URL(source.url), match).toString()
    }

    fun tagsUrl(repo: String): String = "https://api.github.com/repos/$repo/tags?per_page=100"

    /** True when the address itself names the version, so it can stand for the release. */
    fun addressNamesVersion(source: Source): Boolean = source.apk.isBlank() || source.tags.isNotBlank()

    fun fileName(address: String): String =
        address.substringBefore('?').substringAfterLast('/').ifBlank { "download.apk" }
}
