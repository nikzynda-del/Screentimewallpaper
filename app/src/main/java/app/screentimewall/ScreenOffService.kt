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
import android.os.IBinder
import android.os.SystemClock
import android.util.Log

/** Keeps a receiver alive that refreshes the lock screen wallpaper when the screen turns off or on. */
class ScreenOffService : Service() {

    private var registered = false
    private var lastApply = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (action != Intent.ACTION_SCREEN_OFF && action != Intent.ACTION_SCREEN_ON) return
            val now = SystemClock.elapsedRealtime()
            // The "on" event right after an "off" one would just repeat the same picture.
            if (action == Intent.ACTION_SCREEN_ON && now - lastApply < 5_000L) return
            lastApply = now
            val app = context.applicationContext
            Thread {
                try {
                    Renderer.apply(app)
                } catch (e: Exception) {
                    Log.w("ScreenTimeWall", "Could not set wallpaper", e)
                }
            }.start()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onCreate() {
        super.onCreate()
        val channelId = "screentimewall_service"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Wallpaper updates", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Screen time wallpaper")
            .setContentText("Updates the lock screen when the screen turns off or on")
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setOngoing(true)
            .build()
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
    }

    override fun onDestroy() {
        if (registered) unregisterReceiver(receiver)
        registered = false
        super.onDestroy()
    }
}
