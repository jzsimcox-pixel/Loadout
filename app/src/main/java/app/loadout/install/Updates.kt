package app.loadout.install

import android.content.Context
import app.loadout.data.Emulator
import app.loadout.data.Source
import app.loadout.storage.Prefs

enum class UpdateStatus {
    /** The newest release is the one Loadout last installed or checked. */
    CURRENT,

    /** A newer release has been published. */
    AVAILABLE,

    /** Installed before Loadout kept track, so only downloading it can tell. */
    UNCHECKED,

    /** The Play Store or the emulator itself keeps it updated. */
    ELSEWHERE,

    /** Loadout has no download source for it. */
    NO_SOURCE,

    /** The check could not reach the project. */
    FAILED,
}

/**
 * managedBy: who updates it when that is not Loadout. detail: the reason a check failed.
 * latest: what identifies the newest release, when the check reached the project, and
 * latestName: that release's version as a person would write it, when it has one.
 */
data class UpdateRow(
    val emulator: Emulator,
    val name: String,
    val version: String,
    val status: UpdateStatus,
    val managedBy: String? = null,
    val detail: String? = null,
    val latest: String? = null,
    val latestName: String? = null,
)

sealed interface UpdatesView {
    data object Loading : UpdatesView
    data class Ready(val rows: List<UpdateRow>) : UpdatesView
}

/** Works out which installed emulators have a newer release, without downloading any of them. */
object Updates {
    /**
     * A short text naming a source's newest release: the release tag, the file's address when
     * that carries the version, or the server's own fingerprint for a file at a fixed address.
     */
    fun latest(source: Source, fetchText: (String, String) -> String, fingerprint: (String) -> String?): String =
        when {
            source.type == "direct" && !DirectSource.addressNamesVersion(source) ->
                fingerprint(source.apk) ?: throw IllegalStateException("The server doesn't say when the file last changed.")
            source.type == "direct" -> DirectSource.resolve(source) { fetchText(it, "text/html,*/*") }
            else -> GitHubReleases.parse(fetchText(GitHubReleases.latestUrl(source), "application/vnd.github+json")).tag
        }

    private val versionPart = Regex("^v?\\d[\\w.+-]*$", RegexOption.IGNORE_CASE)

    /**
     * The newest release's version in words. A release tag is already that. A download address
     * that carries the version gives it up as the first part that looks like one, and a file
     * at a fixed address has no version to show.
     */
    fun releaseName(latest: String, fingerprinted: Boolean = false): String? = when {
        fingerprinted -> null
        !latest.startsWith("http") -> latest
        else -> latest.substringAfter("://").split('/').drop(1).firstOrNull { versionPart.matches(it) }
    }

    /**
     * Whether an installed app's version is that release. "1.22.2_GIT" is release "1.22.2" and
     * "1.3.0" is release "v1.3.0", but "1.7.40" is not release "1.7.4".
     */
    fun sameVersion(installed: String, release: String): Boolean {
        val have = installed.trim().lowercase().removePrefix("v")
        val want = release.trim().lowercase().removePrefix("v")
        if (want.isEmpty() || !want.first().isDigit()) return false
        return have == want || (have.startsWith(want) && !have[want.length].isLetterOrDigit() && have[want.length] != '.')
    }

    fun compare(known: String?, latest: String): UpdateStatus = when (known) {
        null -> UpdateStatus.UNCHECKED
        latest -> UpdateStatus.CURRENT
        else -> UpdateStatus.AVAILABLE
    }

    /** One row per installed emulator. The same app used by several systems is listed once. */
    fun load(context: Context, emulators: List<Emulator>): UpdatesView {
        val rows = emulators.distinctBy { AppMatcher.baseName(it.name) }.mapNotNull { emulator ->
            val installed = InstallManager.findInstalled(context, emulator) ?: return@mapNotNull null
            val name = AppMatcher.baseName(emulator.name)
            val source = emulator.source
            val managedBy = when {
                installed.fromPlayStore -> "the Play Store"
                emulator.updates == "self" -> "its own updater"
                else -> null
            }
            when {
                managedBy != null -> UpdateRow(emulator, name, installed.version, UpdateStatus.ELSEWHERE, managedBy)
                source == null || !source.downloadable -> UpdateRow(emulator, name, installed.version, UpdateStatus.NO_SOURCE)
                else -> try {
                    val latest = latest(source, { url, accept -> Net.getText(url, accept) }, { Net.fingerprint(it) })
                    val fingerprinted = source.type == "direct" && !DirectSource.addressNamesVersion(source)
                    val latestName = releaseName(latest, fingerprinted)
                    var known = Prefs.loadRelease(context, emulator.name)
                    // Installed before Loadout kept track, but its version says it is the newest
                    // release, so there is nothing to download to find that out.
                    if (known == null && latestName != null && sameVersion(installed.version, latestName)) {
                        Prefs.saveRelease(context, emulator.name, latest)
                        known = latest
                    }
                    UpdateRow(emulator, name, installed.version, compare(known, latest), latest = latest, latestName = latestName)
                } catch (error: Exception) {
                    UpdateRow(emulator, name, installed.version, UpdateStatus.FAILED, detail = error.message)
                }
            }
        }
        return UpdatesView.Ready(rows)
    }

    /**
     * Takes what is installed to be the newest release, for emulators installed before Loadout
     * kept track. Nothing is downloaded; Loadout then speaks up at the next release.
     */
    fun markCurrent(context: Context, rows: List<UpdateRow>): Int {
        val marked = rows.filter { it.status == UpdateStatus.UNCHECKED && it.latest != null }
        for (row in marked) Prefs.saveRelease(context, row.emulator.name, row.latest!!)
        return marked.size
    }
}
