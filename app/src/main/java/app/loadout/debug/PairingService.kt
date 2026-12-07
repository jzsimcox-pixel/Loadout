package app.loadout.debug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.loadout.MainActivity
import app.loadout.R
import io.github.muntashirakon.adb.android.AdbMdns
import io.github.muntashirakon.adb.android.AndroidUtils
import java.util.concurrent.Executors

/**
 * Pairs Loadout with Android's wireless debugging.
 *
 * Android only shows the pairing code while its own code screen is open, and closes that
 * screen as soon as another app comes to the front. So Loadout cannot ask for the code on its
 * own screen. Instead this service waits for the code screen to appear and then asks for the
 * code in a notification, which the user can answer without leaving Android's screen.
 *
 * The notification carries its own number keys, so no keyboard comes up over the code. The
 * older way, typing the code into the notification, is still offered on the same notification.
 */
class PairingService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var finder: AdbMdns? = null

    @Volatile
    private var port = -1

    @Volatile
    private var busy = false

    /** The digits tapped on the keypad so far. */
    @Volatile
    private var typed = ""

    /** What the keypad says above its keys when the last code was refused. */
    @Volatile
    private var refused: String? = null

    // A notification only stays popped up for a few seconds. Showing it again keeps the keys in reach.
    private val keepUp = object : Runnable {
        override fun run() {
            if (!busy && port > 0 && DebugLink.pairing.value != PairState.Paired) {
                show(askForCode(refused))
                main.postDelayed(this, KEEP_UP_MS)
            }
        }
    }

    private fun holdKeypadUp() {
        main.removeCallbacks(keepUp)
        main.postDelayed(keepUp, KEEP_UP_MS)
    }

    private val giveUp = Runnable {
        if (DebugLink.pairing.value != PairState.Paired) {
            DebugLink.pairing.value = PairState.Failed("Pairing timed out. Start it again from Loadout.")
        }
        finish(keepNotification = false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CODE -> {
                val answer = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString().orEmpty()
                typed = ""
                submit(answer.filter(Char::isDigit))
            }
            ACTION_KEY -> key(intent.getIntExtra(EXTRA_KEY, Int.MIN_VALUE))
            ACTION_STOP -> {
                DebugLink.pairing.value = PairState.Idle
                finish(keepNotification = false)
            }
            else -> begin()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        createChannel()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, searching(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            // Some Android versions refuse this kind of background work. Say so instead of crashing.
            DebugLink.pairing.value = PairState.Failed("Android wouldn't let Loadout wait for the code (${e.javaClass.simpleName}).")
            stopSelf()
            return
        }
        DebugLink.pairing.value = PairState.Searching
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, TIMEOUT_MS)
        if (finder == null) {
            finder = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { _, found ->
                port = found
                val settled = busy || DebugLink.pairing.value == PairState.Paired
                if (!settled && found > 0) {
                    DebugLink.pairing.value = PairState.CodeNeeded
                    typed = ""
                    refused = null
                    show(askForCode(null))
                    holdKeypadUp()
                } else if (!settled) {
                    DebugLink.pairing.value = PairState.Searching
                    show(searching("The code screen closed. Open it again."))
                }
            }.also { it.start() }
        }
    }

    /** One tap on the keypad. The sixth digit sends the code. */
    private fun key(key: Int) {
        if (busy) return
        if (port <= 0) {
            show(searching("The code screen closed. Open it again."))
            return
        }
        typed = PairKeys.press(typed, key)
        refused = null
        if (PairKeys.complete(typed)) {
            val code = typed
            typed = ""
            submit(code)
        } else {
            show(askForCode(null))
        }
    }

    /** Brings Loadout back to the front once it is paired and connected, which only the connection is allowed to do. */
    private fun comeBack(): Boolean = try {
        if (DebugLink.connect(this) != LinkResult.Ready) {
            false
        } else {
            val screen = DebugLink.quote("$packageName/${MainActivity::class.java.name}")
            DebugLink.run(this, "cmd statusbar collapse; am start -n $screen --activity-single-top --activity-reorder-to-front")
            true
        }
    } catch (_: Throwable) {
        false
    }

    private fun submit(code: String) {
        val target = port
        if (code.length != 6) {
            show(askForCode("That wasn't 6 digits. Try again."))
            return
        }
        if (target <= 0) {
            show(searching("The code screen closed. Open it again."))
            return
        }
        busy = true
        DebugLink.pairing.value = PairState.Pairing
        show(working())
        worker.execute {
            val error = try {
                LoadoutAdb.get(this).pair(AndroidUtils.getHostIpAddress(this), target, code)
                null
            } catch (e: Throwable) {
                e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            }
            busy = false
            if (error == null) {
                DebugLink.markPaired(this, true)
                DebugLink.pairing.value = PairState.Paired
                // When Loadout could not bring itself back, the notification stays to be tapped.
                val back = comeBack()
                main.post { finish(keepNotification = !back) }
            } else {
                DebugLink.pairing.value = PairState.Failed(error)
                if (port > 0) {
                    refused = "That didn't work. Check the code and try again."
                    show(askForCode(refused))
                    main.post { holdKeypadUp() }
                } else {
                    show(searching("That didn't work. Open the code screen again."))
                }
            }
        }
    }

    private fun finish(keepNotification: Boolean) {
        main.removeCallbacks(giveUp)
        main.removeCallbacks(keepUp)
        try {
            finder?.stop()
        } catch (_: Exception) {
            // Discovery may already have stopped.
        }
        finder = null
        if (keepNotification) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            show(done())
        } else {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(giveUp)
        main.removeCallbacks(keepUp)
        try {
            finder?.stop()
        } catch (_: Exception) {
            // Already stopped.
        }
        worker.shutdown()
        super.onDestroy()
    }

    // ----------------------------------------------------------- notifications

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, "Wireless debugging pairing", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "Asks for the pairing code while Android's code screen is open."
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        // The keypad is shown again every few seconds to stay in view, so it must make no sound.
        val keys = NotificationChannel(CHANNEL_KEYS, "Wireless debugging keypad", NotificationManager.IMPORTANCE_HIGH)
        keys.description = "Number keys for the pairing code, shown over Android's code screen."
        keys.setSound(null, null)
        keys.enableVibration(false)
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(keys)
    }

    private fun show(notification: Notification) {
        try {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notifications were switched off. The setup screen says so.
        }
    }

    private fun base(title: String, text: String): NotificationCompat.Builder =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

    private fun stopAction(): NotificationCompat.Action {
        val intent = Intent(this, PairingService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 2, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Action.Builder(0, "Cancel", pending).build()
    }

    private fun searching(note: String?): Notification =
        base(
            "Loadout is waiting for the pairing code",
            (note?.let { "$it " } ?: "") + "In Developer options, tap the words \"Wireless debugging\" (not the switch) to open it, then tap \"Pair device with pairing code\".",
        ).setOngoing(true).setOnlyAlertOnce(note == null).addAction(stopAction()).build()

    private fun askForCode(note: String?): Notification {
        val intent = Intent(this, PairingService::class.java).setAction(ACTION_CODE)
        // Mutable so Android can attach what the user types.
        val pending = PendingIntent.getService(this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val input = RemoteInput.Builder(KEY_CODE).setLabel("6-digit pairing code").build()
        val action = NotificationCompat.Action.Builder(0, "Type it instead", pending).addRemoteInput(input).build()
        return NotificationCompat.Builder(this, CHANNEL_KEYS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Tap the pairing code")
            .setContentText("Tap the 6 digits Android is showing. Leave Android's code screen open.")
            .setSubText(note ?: "Tap the 6 digits Android is showing")
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(keypad(R.layout.pair_keypad_row))
            .setCustomHeadsUpContentView(keypad(R.layout.pair_keypad))
            .setCustomBigContentView(keypad(R.layout.pair_keypad))
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .addAction(action)
            .addAction(stopAction())
            .build()
    }

    /** The number keys, each sending its digit back to this service. */
    private fun keypad(layout: Int): RemoteViews {
        val views = RemoteViews(packageName, layout)
        views.setTextViewText(R.id.kcode, PairKeys.shown(typed))
        val digits = listOf(R.id.k0, R.id.k1, R.id.k2, R.id.k3, R.id.k4, R.id.k5, R.id.k6, R.id.k7, R.id.k8, R.id.k9)
        digits.forEachIndexed { digit, id -> views.setOnClickPendingIntent(id, tap(digit)) }
        views.setOnClickPendingIntent(R.id.kdel, tap(PairKeys.DELETE))
        return views
    }

    private fun tap(key: Int): PendingIntent {
        val intent = Intent(this, PairingService::class.java).setAction(ACTION_KEY).putExtra(EXTRA_KEY, key)
        // A request code of its own for each key, or Android would hand every key the same digit.
        return PendingIntent.getService(this, KEY_REQUEST + key, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun working(): Notification =
        base("Pairing…", "Checking the code with Android.").setOngoing(true).setProgress(0, 0, true).build()

    private fun done(): Notification {
        return base("Paired with Loadout", "Tap here to go back to Loadout and finish.")
            .setAutoCancel(true)
            .setContentIntent(GuideNotice.returnIntent(this))
            .build()
    }

    companion object {
        private const val CHANNEL = "pairing"
        private const val CHANNEL_KEYS = "pairing-keys"
        private const val NOTIFICATION_ID = 41
        private const val KEY_CODE = "code"
        private const val ACTION_CODE = "app.loadout.debug.CODE"
        private const val ACTION_STOP = "app.loadout.debug.STOP"
        private const val ACTION_KEY = "app.loadout.debug.KEY"
        private const val EXTRA_KEY = "key"
        private const val KEY_REQUEST = 100
        private const val KEEP_UP_MS = 3000L
        private const val TIMEOUT_MS = 5 * 60 * 1000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PairingService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, PairingService::class.java).setAction(ACTION_STOP))
        }
    }
}
