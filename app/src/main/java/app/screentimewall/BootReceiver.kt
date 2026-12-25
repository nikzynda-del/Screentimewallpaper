package app.screentimewall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the update service after the phone reboots, if it was switched on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Prefs.serviceEnabled(context)) {
            try {
                context.startForegroundService(Intent(context, ScreenOffService::class.java))
            } catch (e: Exception) {
                // Some systems block this; the user can switch the service on again in the app.
            }
        }
    }
}
