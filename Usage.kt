package app.screentimewall

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.Calendar

/** Reads how long the screen was on today, from Android's usage events. */
object Usage {
    fun hasAccess(c: Context): Boolean {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Milliseconds with the screen on since local midnight. */
    fun screenOnMillis(c: Context): Long {
        val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val events = usm.queryEvents(cal.timeInMillis, now)
        val e = UsageEvents.Event()
        var total = 0L
        var onSince = -1L
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.SCREEN_INTERACTIVE) {
                if (onSince < 0) onSince = e.timeStamp
            } else if (e.eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                if (onSince >= 0) {
                    total += e.timeStamp - onSince
                    onSince = -1L
                }
            }
        }
        // Screen is still on (or the "off" event has not been logged yet).
        if (onSince >= 0) total += now - onSince
        return total
    }
}
