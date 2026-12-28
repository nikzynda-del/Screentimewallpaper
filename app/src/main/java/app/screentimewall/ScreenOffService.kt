package app.screentimewall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Keeps a receiver alive that reacts when the screen turns off or on, runs a second
 * once-a-second check for the eye break reminder, and shows the countdown in its notification.
 */
class ScreenOffService : Service() {

    private val channelId = "screentimewall_service"
    private var registered = false
    private var shownKey = -1L
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            BreakReminder.checkDue(applicationContext)
            refreshNotification()
            handler.postDelayed(this, 1000L)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    ScreenEvents.onScreenOff(context)
                    handler.removeCallbacks(ticker)
                    refreshNotification()
                }
                Intent.ACTION_SCREEN_ON -> {
                    ScreenEvents.onScreenOn(context)
                    handler.removeCallbacks(ticker)
                    handler.post(ticker)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun buildNotification(): Notification {
        val due = BreakReminder.dueWallClock(this)
        val b = Notification.Builder(this, channelId)
            .setContentTitle("Screen time wallpaper")
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setOngoing(true)
        if (due > 0L) {
            b.setContentText("Next eye break in")
            b.setUsesChronometer(true)
            b.setChronometerCountDown(true)
            b.setShowWhen(true)
            b.setWhen(due)
        } else {
            b.setContentText("Waiting (screen off or reminder off)")
        }
        return b.build()
    }

    private fun refreshNotification() {
        val key = BreakReminder.dueKey(this)
        if (key == shownKey) return
        shownKey = key
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(1, buildNotification())
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Wallpaper updates", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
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
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) handler.post(ticker) else refreshNotification()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        if (registered) unregisterReceiver(receiver)
        registered = false
        super.onDestroy()
    }
}
