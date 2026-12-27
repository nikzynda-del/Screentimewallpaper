package app.screentimewall

import android.content.Context
import android.graphics.Color

/** Small wrapper around SharedPreferences for all settings. */
object Prefs {
    private const val FILE = "screentimewall"

    private fun p(c: Context) =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun bgColor(c: Context): Int = p(c).getInt("bg_color", Color.BLACK)
    fun setBgColor(c: Context, v: Int) = p(c).edit().putInt("bg_color", v).apply()

    fun textColor(c: Context): Int = p(c).getInt("text_color", Color.WHITE)
    fun setTextColor(c: Context, v: Int) = p(c).edit().putInt("text_color", v).apply()

    fun photoUri(c: Context): String? = p(c).getString("photo_uri", null)
    fun setPhotoUri(c: Context, v: String?) = p(c).edit().putString("photo_uri", v).apply()

    fun showSeconds(c: Context): Boolean = p(c).getBoolean("show_seconds", true)
    fun setShowSeconds(c: Context, v: Boolean) = p(c).edit().putBoolean("show_seconds", v).apply()

    fun showCaption(c: Context): Boolean = p(c).getBoolean("show_caption", true)
    fun setShowCaption(c: Context, v: Boolean) = p(c).edit().putBoolean("show_caption", v).apply()

    fun format(c: Context): Int = p(c).getInt("format", 0)
    fun setFormat(c: Context, v: Int) = p(c).edit().putInt("format", v).apply()

    fun breakEnabled(c: Context): Boolean = p(c).getBoolean("break_enabled", false)
    fun setBreakEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("break_enabled", v).apply()

    fun breakMinutes(c: Context): Int = p(c).getInt("break_minutes", 15).coerceIn(5, 60)
    fun setBreakMinutes(c: Context, v: Int) = p(c).edit().putInt("break_minutes", v.coerceIn(5, 60)).apply()

    fun breakSeconds(c: Context): Int = p(c).getInt("break_seconds", 20).coerceIn(10, 120)
    fun setBreakSeconds(c: Context, v: Int) = p(c).edit().putInt("break_seconds", v.coerceIn(10, 120)).apply()

    fun breakOverlay(c: Context): Boolean = p(c).getBoolean("break_overlay", true)
    fun setBreakOverlay(c: Context, v: Boolean) = p(c).edit().putBoolean("break_overlay", v).apply()

    fun breakSessionStart(c: Context): Long = p(c).getLong("break_session_start", 0L)
    fun setBreakSessionStart(c: Context, v: Long) = p(c).edit().putLong("break_session_start", v).apply()

    fun alsoHome(c: Context): Boolean = p(c).getBoolean("also_home", false)
    fun setAlsoHome(c: Context, v: Boolean) = p(c).edit().putBoolean("also_home", v).apply()

    fun serviceEnabled(c: Context): Boolean = p(c).getBoolean("service_enabled", false)
    fun setServiceEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("service_enabled", v).apply()
}
