package app.screentimewall

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Fires when the system alarm for the eye break goes off. */
class BreakAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BreakReminder.onAlarm(context)
    }
}

/** Reminds you to look into the distance after a stretch of continuous phone use. */
object BreakReminder {
    private const val CHANNEL = "screentimewall_break"
    private const val NOTIFICATION_ID = 2
    private const val ALARM_REQUEST = 77

    /** Turning the screen off always starts a new count (0 = no grace period). */
    private const val RESET_GAP_MS = 0L

    private var appContext: Context? = null
    private var screenOn = false
    private var screenOffAt = 0L
    private var lastRealOn = 0L

    /** SystemClock.elapsedRealtime() when the next reminder is due; 0 means none planned. */
    private var nextDue = 0L

    /** SystemClock.elapsedRealtime() the alarm was planned for (used only by the log). */
    private var armedAt = 0L

    /** Call when a component starts, to pick up a screen that is already on. */
    fun start(c: Context) {
        val app = c.applicationContext
        appContext = app
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) handleOn(app, false) else onScreenOff(app)
    }

    /** Starts counting the interval again from now (after changing the interval). */
    fun restart(c: Context) {
        nextDue = 0L
        start(c)
    }

    fun cancel(c: Context) {
        nextDue = 0L
        cancelAlarm(c.applicationContext)
        BreakOverlay.dismiss()
    }

    /** The screen really turned on (a system event). */
    fun onScreenOn(c: Context) {
        handleOn(c.applicationContext, true)
    }

    /** Fires the reminder if it is due. The foreground service calls this every second. */
    fun checkDue(c: Context) {
        val app = c.applicationContext
        if (!screenOn || nextDue == 0L || !Prefs.breakEnabled(app)) return
        if (SystemClock.elapsedRealtime() >= nextDue) onAlarm(app)
    }

    /** Changes whenever the planned reminder changes; 0 when nothing is planned. */
    fun dueKey(c: Context): Long =
        if (screenOn && nextDue != 0L && Prefs.breakEnabled(c.applicationContext)) nextDue else 0L

    /** Wall-clock time of the next reminder, or 0. */
    fun dueWallClock(c: Context): Long {
        val key = dueKey(c)
        return if (key == 0L) 0L else System.currentTimeMillis() + (key - SystemClock.elapsedRealtime())
    }

    private fun newSession(app: Context, now: Long, interval: Long) {
        nextDue = now + interval
        Prefs.setBreakSessionStart(app, System.currentTimeMillis())
    }

    private fun handleOn(app: Context, real: Boolean) {
        appContext = app
        if (!Prefs.breakEnabled(app)) {
            cancelAlarm(app)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val interval = Prefs.breakMinutes(app) * 60_000L
        if (real) {
            // The service and the wallpaper both report the same event: handle it once.
            if (now - lastRealOn < 1_500L) {
                arm(app)
                return
            }
            lastRealOn = now
            val continuing = !screenOn && screenOffAt != 0L &&
                now - screenOffAt < RESET_GAP_MS && nextDue > now
            // A real "screen on" with the old state still saying "on" means we missed the
            // "off" event, so it is always a fresh session.
            if (!continuing) newSession(app, now, interval)
            screenOn = true
        } else if (!screenOn || nextDue <= now) {
            newSession(app, now, interval)
            screenOn = true
        }
        arm(app)
    }

    fun onScreenOff(c: Context) {
        val app = c.applicationContext
        appContext = app
        cancelAlarm(app)
        BreakOverlay.dismiss()
        if (screenOn) {
            screenOn = false
            screenOffAt = SystemClock.elapsedRealtime()
        }
    }

    /** Called by the system alarm. */
    fun onAlarm(c: Context) {
        val app = c.applicationContext
        appContext = app
        if (!Prefs.breakEnabled(app)) return
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) return
        val now = SystemClock.elapsedRealtime()
        val interval = Prefs.breakMinutes(app) * 60_000L
        val sinceSession = System.currentTimeMillis() - Prefs.breakSessionStart(app)
        // An alarm that arrives right as the screen turns on, or before a full interval of
        // use, is a leftover from an earlier session: drop it and plan a proper one.
        if (now - lastRealOn < 3_000L || sinceSession < interval - 10_000L) {
            logAlarm(app, "ignored: too early")
            handleOn(app, false)
            return
        }
        screenOn = true
        val seconds = Prefs.breakSeconds(app)
        val useOverlay = Prefs.breakOverlay(app) && BreakOverlay.canShow(app)
        logAlarm(app, if (useOverlay) "break screen shown" else "notification only")
        nextDue = now + seconds * 1000L + interval
        arm(app)
        if (useOverlay) {
            BreakOverlay.show(app, seconds)
        } else {
            notifyBreak(app)
        }
    }

    private fun pending(app: Context): PendingIntent {
        val intent = Intent(app, BreakAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            app, ALARM_REQUEST, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun arm(app: Context) {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = SystemClock.elapsedRealtime()
        val at = now + maxOf(nextDue - now, 1_000L)
        val pi = pending(app)
        armedAt = at
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        } catch (e: Exception) {
            Log.w("ScreenTimeWall", "Could not set the alarm", e)
        }
    }

    private fun cancelAlarm(app: Context) {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(app))
    }

    /** Temporary diagnostics: a quiet notification saying how late the alarm arrived. */
    private fun logAlarm(app: Context, what: String) {
        try {
            val now = SystemClock.elapsedRealtime()
            val late = if (armedAt == 0L) "?" else ((now - armedAt) / 1000L).toString()
            val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date())
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("screentimewall_log", "Reminder log", NotificationManager.IMPORTANCE_LOW)
            )
            val n = Notification.Builder(app, "screentimewall_log")
                .setContentTitle("Reminder log")
                .setContentText("Fired at " + time + ", " + late + " s after it was due: " + what)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .build()
            nm.notify(3, n)
        } catch (e: Exception) {
            // Diagnostics only.
        }
    }

    private fun notifyBreak(app: Context) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(CHANNEL, "Przerwy dla oczu", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null, null)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 300, 150, 300)
        nm.createNotificationChannel(channel)
        val n = Notification.Builder(app, CHANNEL)
            .setContentTitle("Przerwa dla oczu")
            .setContentText("Odłóż telefon i spójrz w dal przez " + Prefs.breakSeconds(app) + " sekund.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }
}

/** Full-screen countdown shown over every app. Hold the button for 5 seconds to skip it. */
object BreakOverlay {
    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var view: View? = null
    private var number: TextView? = null
    private var endAt = 0L
    private var focusRequest: AudioFocusRequest? = null
    private var windowManager: WindowManager? = null

    /** True when the break screen can be drawn: accessibility helper on, or the overlay permission. */
    fun canShow(c: Context): Boolean =
        BreakAccessibilityService.instance != null || Settings.canDrawOverlays(c.applicationContext)

    private val skip = Runnable { dismiss() }

    private val tick = object : Runnable {
        override fun run() {
            val left = ((endAt - SystemClock.elapsedRealtime() + 999L) / 1000L).toInt()
            if (left <= 0) {
                dismiss()
                return
            }
            number?.text = left.toString()
            handler.postDelayed(this, 250L)
        }
    }

    fun show(c: Context, seconds: Int) {
        val app = c.applicationContext
        if (view != null || !canShow(app)) return
        appContext = app
        val density = app.resources.displayMetrics.density
        val pad = (24 * density).toInt()

        val root = LinearLayout(app)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER
        root.setBackgroundColor(0xF2000000.toInt())
        root.setPadding(pad, pad, pad, pad)
        root.isClickable = true

        val title = TextView(app)
        title.text = "Przerwa dla oczu"
        title.textSize = 26f
        title.setTextColor(0xFFFFFFFF.toInt())
        title.gravity = Gravity.CENTER
        root.addView(title)

        val hint = TextView(app)
        hint.text = "Odłóż telefon i spójrz w dal."
        hint.textSize = 18f
        hint.setTextColor(0xFFBBBBBB.toInt())
        hint.gravity = Gravity.CENTER
        hint.setPadding(0, pad / 2, 0, pad)
        root.addView(hint)

        val count = TextView(app)
        count.textSize = 96f
        count.setTextColor(0xFFFFFFFF.toInt())
        count.gravity = Gravity.CENTER
        count.text = seconds.toString()
        root.addView(count)

        val button = Button(app)
        button.text = "Potrzebuję telefonu (przytrzymaj 5 s)"
        button.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> handler.postDelayed(skip, 5_000L)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(skip)
            }
            true
        }
        val bp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        bp.topMargin = pad * 2
        root.addView(button, bp)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (BreakAccessibilityService.instance != null) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        val wm = (BreakAccessibilityService.instance ?: app)
            .getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            wm.addView(root, lp)
        } catch (e: Exception) {
            Log.w("ScreenTimeWall", "Could not show the break screen", e)
            return
        }
        view = root
        windowManager = wm
        number = count
        endAt = SystemClock.elapsedRealtime() + seconds * 1000L
        vibrate(app)
        pauseMedia(app)
        handler.post(tick)
    }

    fun dismiss() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(skip)
        val app = appContext
        val v = view
        if (app != null && v != null) {
            try {
                val wm = windowManager ?: (app.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                wm.removeView(v)
            } catch (e: Exception) {
                // Already removed.
            }
            resumeMedia(app)
        }
        view = null
        windowManager = null
        number = null
    }

    @Suppress("DEPRECATION")
    private fun vibrate(app: Context) {
        try {
            val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
        } catch (e: Exception) {
            // No vibrator available.
        }
    }

    /** Asks other apps to pause their sound while the break screen is up. */
    private fun pauseMedia(app: Context) {
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener { }
                .build()
            am.requestAudioFocus(req)
            focusRequest = req
        } catch (e: Exception) {
            // Best effort only.
        }
    }

    private fun resumeMedia(app: Context) {
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
        } catch (e: Exception) {
            // Best effort only.
        }
        focusRequest = null
    }
}

/** Single place that reacts to the screen turning off or on, so duplicates are skipped. */
object ScreenEvents {
    private var lastRefresh = 0L
    private val lock = Any()

    fun onScreenOff(c: Context) {
        val app = c.applicationContext
        BreakReminder.onScreenOff(app)
        refreshWallpaper(app, 2_000L)
    }

    fun onScreenOn(c: Context) {
        val app = c.applicationContext
        BreakReminder.onScreenOn(app)
        // An "on" right after an "off" would just repeat the same picture.
        refreshWallpaper(app, 5_000L)
    }

    private fun refreshWallpaper(app: Context, minGapMs: Long) {
        synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastRefresh < minGapMs) return
            lastRefresh = now
        }
        Thread {
            try {
                Renderer.apply(app)
            } catch (e: Exception) {
                Log.w("ScreenTimeWall", "Could not refresh the lock screen", e)
            }
        }.start()
    }
}

/**
 * Optional helper. The system does not put accessibility services to sleep, so this keeps the
 * eye break timer running while other apps are open and draws the break screen without needing
 * the "display over other apps" permission. It does not read anything from the screen.
 */
class BreakAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var registered = false

    private val ticker = object : Runnable {
        override fun run() {
            BreakReminder.checkDue(applicationContext)
            handler.postDelayed(this, 1000L)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> ScreenEvents.onScreenOff(context)
                Intent.ACTION_SCREEN_ON -> ScreenEvents.onScreenOn(context)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        val filter = IntentFilter()
        filter.addAction(Intent.ACTION_SCREEN_OFF)
        filter.addAction(Intent.ACTION_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        registered = true
        BreakReminder.start(this)
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used: the service never looks at the screen content.
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        handler.removeCallbacks(ticker)
        if (registered) {
            try {
                unregisterReceiver(receiver)
            } catch (e: Exception) {
                // Already unregistered.
            }
            registered = false
        }
        BreakOverlay.dismiss()
        instance = null
        return super.onUnbind(intent)
    }

    companion object {
        @Volatile
        var instance: BreakAccessibilityService? = null
    }
}
