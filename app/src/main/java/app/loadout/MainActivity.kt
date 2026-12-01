package app.loadout

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import app.loadout.data.Recipes
import app.loadout.install.UpdateWatch
import app.loadout.ui.LoadoutApp
import java.io.File

class MainActivity : ComponentActivity() {
    /** Bumped every time the app returns to the foreground, so screens can re-check state. */
    private val resumeCount = mutableIntStateOf(0)

    /** Where a notification asked to go, and a count so the same place can be asked for twice. */
    private val openRequest = mutableStateOf<Pair<String, Int>?>(null)

    private fun noteOpenRequest(from: Intent?) {
        val where = from?.getStringExtra(UpdateWatch.OPEN_EXTRA) ?: return
        openRequest.value = where to (openRequest.value?.second ?: 0) + 1
        from.removeExtra(UpdateWatch.OPEN_EXTRA)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        noteOpenRequest(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        noteOpenRequest(intent)
        val catalog = Recipes.parse(assets.open("recipes.json").bufferedReader().use { it.readText() })
        val crashFile = File(filesDir, "last-crash.txt")
        if (!crashHandlerInstalled) {
            crashHandlerInstalled = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    crashFile.writeText(Log.getStackTraceString(error).take(6000))
                } catch (_: Throwable) {
                    // Recording the crash must never get in the way of it.
                }
                previous?.uncaughtException(thread, error)
            }
        }
        val crashReport = try {
            crashFile.takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        setContent {
            LoadoutApp(
                catalog = catalog,
                resumeCount = resumeCount.intValue,
                openRequest = openRequest.value,
                crashReport = crashReport,
                onCrashSeen = { crashFile.delete() },
            )
        }
    }

    companion object {
        private var crashHandlerInstalled = false
    }

    override fun onResume() {
        super.onResume()
        resumeCount.intValue += 1
    }
}
