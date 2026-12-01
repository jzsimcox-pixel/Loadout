package app.loadout.install

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.loadout.MainActivity
import app.loadout.data.Catalog
import app.loadout.data.Emulator
import app.loadout.data.Recipes
import app.loadout.storage.Prefs

/** What the last look for updates found: the emulators with a newer release, and when it looked. */
data class UpdateTally(val names: List<String>, val checkedAt: Long) {
    val count: Int get() = names.size
}

/** The parts of watching for updates that need no Android, so they can be tested. */
object UpdateTallies {
    /** Often enough to be useful, seldom enough that the projects are not asked all day. */
    const val FRESH_FOR_MS = 6 * 60 * 60 * 1000L

    private const val SEPARATOR = "\n"

    fun encode(tally: UpdateTally): String = (listOf(tally.checkedAt.toString()) + tally.names).joinToString(SEPARATOR)

    fun decode(text: String?): UpdateTally? {
        val lines = text?.split(SEPARATOR)?.filter { it.isNotBlank() } ?: return null
        val checkedAt = lines.firstOrNull()?.toLongOrNull() ?: return null
        return UpdateTally(lines.drop(1), checkedAt)
    }

    /** The emulators with a newer release, by name. */
    fun available(rows: List<UpdateRow>): List<String> = rows.filter { it.status == UpdateStatus.AVAILABLE }.map { it.name }.sorted()

    fun isFresh(tally: UpdateTally?, now: Long): Boolean = tally != null && now - tally.checkedAt in 0 until FRESH_FOR_MS

    /**
     * Whether to tell the user. Only when something is waiting that the last notice did not
     * already name, so the same update is not announced again every day.
     */
    fun worthTelling(names: List<String>, told: List<String>): Boolean = names.any { it !in told }

    fun title(names: List<String>): String = if (names.size == 1) "1 emulator update is out" else "${names.size} emulator updates are out"
}

/**
 * Keeps an eye on updates when the Updates screen is not open: a count for the sidebar, and,
 * if the user asks for it, a check once a day that posts a notification.
 */
object UpdateWatch {
    const val OPEN_EXTRA = "open"
    const val OPEN_UPDATES = "updates"

    private const val TALLY = "update-tally"
    private const val TOLD = "update-told"
    private const val WATCHED = "update-emulators"
    private const val NOTIFY = "update-notify"
    private const val CHANNEL = "updates"
    private const val NOTICE_ID = 43
    private const val JOB_ID = 4301
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    fun tally(context: Context): UpdateTally? = UpdateTallies.decode(Prefs.loadOption(context, TALLY))

    /** Records what a check found, whoever ran it. */
    fun record(context: Context, rows: List<UpdateRow>): UpdateTally {
        val tally = UpdateTally(UpdateTallies.available(rows), System.currentTimeMillis())
        Prefs.saveOption(context, TALLY, UpdateTallies.encode(tally))
        return tally
    }

    /** Remembers which emulators the user's setup uses, for a check made while the app is closed. */
    fun watch(context: Context, emulators: List<Emulator>) {
        val names = emulators.map { it.name }.distinct().joinToString("\n")
        if (names != Prefs.loadOption(context, WATCHED)) Prefs.saveOption(context, WATCHED, names)
    }

    private fun watched(context: Context, catalog: Catalog): List<Emulator> {
        val names = Prefs.loadOption(context, WATCHED)?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
        val all = catalog.systems.flatMap { listOf(it.emulator) + it.alternates }
        return names.mapNotNull { name -> all.firstOrNull { it.name == name } }
    }

    /** Looks now, unless a look from the last few hours is still good. Runs off the main thread. */
    fun refresh(context: Context, emulators: List<Emulator>, force: Boolean = false): UpdateTally? {
        val last = tally(context)
        if (!force && UpdateTallies.isFresh(last, System.currentTimeMillis())) return last
        val view = Updates.load(context, emulators) as? UpdatesView.Ready ?: return last
        // A look that reached nobody says nothing new, so the last answer stands.
        if (view.rows.isNotEmpty() && view.rows.all { it.status == UpdateStatus.FAILED }) return last
        return record(context, view.rows)
    }

    fun notifying(context: Context): Boolean = Prefs.loadOption(context, NOTIFY) == "on"

    /** Switches the daily check on or off. Android keeps the schedule across restarts. */
    fun setNotifying(context: Context, on: Boolean) {
        Prefs.saveOption(context, NOTIFY, if (on) "on" else "off")
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!on) {
            scheduler.cancel(JOB_ID)
            return
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(DAY_MS)
            .setPersisted(true)
            .build()
        scheduler.schedule(job)
    }

    /** The daily check itself: look, and say so if something new is waiting. */
    fun checkAndTell(context: Context) {
        val catalog = Recipes.parse(context.assets.open("recipes.json").bufferedReader().use { it.readText() })
        val tally = refresh(context, watched(context, catalog), force = true) ?: return
        val told = Prefs.loadOption(context, TOLD)?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
        if (!UpdateTallies.worthTelling(tally.names, told)) {
            // Once an update has been installed it drops off the told list, so its next one is news again.
            if (told.any { it !in tally.names }) Prefs.saveOption(context, TOLD, told.filter { it in tally.names }.joinToString("\n"))
            return
        }
        if (tell(context, tally.names)) Prefs.saveOption(context, TOLD, tally.names.joinToString("\n"))
    }

    private fun tell(context: Context, names: List<String>): Boolean {
        val app = context.applicationContext
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return false
        val manager = app.getSystemService(NotificationManager::class.java) ?: return false
        val channel = NotificationChannel(CHANNEL, "Emulator updates", NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = "Says when an emulator Loadout installed has a newer release."
        manager.createNotificationChannel(channel)
        val open = Intent(app, MainActivity::class.java)
            .putExtra(OPEN_EXTRA, OPEN_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(app, 8, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = names.joinToString(", ")
        val notice = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(UpdateTallies.title(names))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        return try {
            manager.notify(NOTICE_ID, notice)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun clearNotice(context: Context) {
        context.applicationContext.getSystemService(NotificationManager::class.java)?.cancel(NOTICE_ID)
    }
}

/** Android runs this about once a day while the user has update notices switched on. */
class UpdateCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try {
                UpdateWatch.checkAndTell(applicationContext)
            } catch (_: Exception) {
                // A check that fails is simply tried again the next day.
            }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
