package app.loadout.install

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File

/** One published driver build. files: the driver packages it offers. saved: already downloaded. */
data class DriverRow(
    val tag: String,
    val title: String,
    val fit: DriverFit,
    val files: List<ReleaseAsset>,
    val saved: Boolean,
)

enum class DriverFit { LISTED, OTHER, UNSAID }

sealed interface DriversView {
    data object Loading : DriversView
    data class Failed(val message: String) : DriversView

    /** gpu: the graphics chip's name, or null when Loadout does not know this chipset. */
    data class Ready(val gpu: String?, val folder: String, val rows: List<DriverRow>) : DriversView
}

/** Reads which graphics chip the device has and what a driver's notes say it is for. */
object DriverGuide {
    private val gpus = mapOf(
        "8250" to 650,
        "8350" to 660,
        "8450" to 730,
        "8475" to 730,
        "8550" to 740,
        "8650" to 750,
        "8750" to 830,
    )

    /** The Adreno model for a chipset code such as "QCS8550", or null when it is not a known Snapdragon. */
    fun adreno(chipset: String): Int? {
        val digits = Regex("(?:SM|QCS|QCM)(\\d{4})").find(chipset.uppercase())?.groupValues?.get(1)
        return gpus[digits]
    }

    /**
     * What a release's own title and notes say about this graphics chip. A note such as
     * "a7xx" covers the whole 700 series; "a740" names one model.
     */
    fun fit(notes: String, adreno: Int?): DriverFit {
        if (adreno == null) return DriverFit.UNSAID
        val named = Regex("\\ba(?:dreno\\s*)?(\\d)(\\d\\d|xx)(?![\\dx])", RegexOption.IGNORE_CASE).findAll(notes)
            .map { it.groupValues[1] to it.groupValues[2].lowercase() }.toList()
        if (named.isEmpty()) return DriverFit.UNSAID
        val series = (adreno / 100).toString()
        val model = (adreno % 100).toString().padStart(2, '0')
        val listed = named.any { (s, m) -> s == series && (m == "xx" || m == model) }
        return if (listed) DriverFit.LISTED else DriverFit.OTHER
    }
}

/** Lists the newest graphics drivers and saves the chosen ones where an emulator can import them. */
object Drivers {
    const val REPO = "K11MCH1/AdrenoToolsDrivers"
    private const val COUNT = 12

    fun folder(): File = File(Environment.getExternalStorageDirectory(), "Drivers")

    private fun home(tag: String): File = File(folder(), tag.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    private fun chipset(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else Build.HARDWARE.orEmpty()

    fun load(context: Context): DriversView {
        val adreno = DriverGuide.adreno(chipset())
        val releases = try {
            GitHubReleases.parseList(Net.getText(GitHubReleases.listUrl(REPO, COUNT)))
        } catch (error: Exception) {
            return DriversView.Failed(error.message ?: "Loadout couldn't reach the driver list.")
        }
        val rows = releases.mapNotNull { release ->
            val files = release.assets.filter { it.name.endsWith(".zip", ignoreCase = true) }
            if (files.isEmpty()) return@mapNotNull null
            DriverRow(
                tag = release.tag,
                title = release.name?.takeIf { it.isNotBlank() } ?: release.tag,
                fit = DriverGuide.fit("${release.name.orEmpty()} ${release.body.orEmpty()}", adreno),
                files = files,
                saved = files.all { File(home(release.tag), it.name).isFile },
            )
        }
        return DriversView.Ready(adreno?.let { "Adreno $it" }, folder().path, rows)
    }

    /** Downloads a release's driver packages. Returns the names that could not be saved. */
    fun download(row: DriverRow): List<String> = row.files.filter { file ->
        try {
            val target = File(home(row.tag), file.name)
            if (!target.isFile) Net.download(file.url, target) { }
            false
        } catch (_: Exception) {
            true
        }
    }.map { it.name }
}
