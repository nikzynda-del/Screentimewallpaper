package app.screentimewall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

/** Reminds you to look into the distance after a stretch of continuous phone use. */
object BreakReminder {
    private const val CHANNEL = "screentimewall_break"
    private const val NOTIFICATION_ID = 2

    /** A screen-off gap this long counts as a real break and restarts the timer. */
    private const val RESET_GAP_MS = 20_000L

    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var screenOn = false
    private var streakStart = 0L
    private var screenOffAt = 0L

    private val fire = Runnable {
        val app = appContext
        if (app != null && Prefs.breakEnabled(app) && screenOn) {
            notifyBreak(app)
            schedule(app)
        }
    }

    /** Call when a component starts, to pick up a screen that is already on. */
    fun start(c: Context) {
        val app = c.applicationContext
        appContext = app
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) onScreenOn(app) else onScreenOff(app)
    }

    fun cancel() {
        handler.removeCallbacks(fire)
    }

    fun onScreenOn(c: Context) {
        val app = c.applicationContext
        appContext = app
        if (!Prefs.breakEnabled(app)) {
            handler.removeCallbacks(fire)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!screenOn) {
            if (streakStart == 0L || screenOffAt == 0L || now - screenOffAt >= RESET_GAP_MS) {
                streakStart = now
            }
            screenOn = true
        }
        schedule(app)
    }

    fun onScreenOff(c: Context) {
        appContext = c.applicationContext
        handler.removeCallbacks(fire)
        if (screenOn) {
            screenOn = false
            screenOffAt = SystemClock.elapsedRealtime()
        }
    }

    private fun schedule(app: Context) {
        handler.removeCallbacks(fire)
        val interval = Prefs.breakMinutes(app) * 60_000L
        val elapsed = SystemClock.elapsedRealtime() - streakStart
        val next = (elapsed / interval + 1) * interval
        handler.postDelayed(fire, next - elapsed)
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
            .setContentText("Odłóż telefon i spójrz w dal przez 20 sekund.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .build()
        nm.notify(NOTIFICATION_ID, n)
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
