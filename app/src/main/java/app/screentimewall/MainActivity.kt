package app.screentimewall

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** One simple screen: pick colors, photo and format, preview, apply, and switch on auto-update. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var preview: ImageView

    private val palette = intArrayOf(
        Color.BLACK,
        0xFF212121.toInt(),
        Color.WHITE,
        0xFF0D47A1.toInt(),
        0xFFB71C1C.toInt(),
        0xFF1B5E20.toInt(),
        0xFFF9A825.toInt(),
        0xFF4A148C.toInt()
    )

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(56), dp(16), dp(32))

        val title = TextView(this)
        title.text = "Screen time wallpaper"
        title.textSize = 24f
        root.addView(title)

        status = TextView(this)
        status.textSize = 16f
        status.setPadding(0, dp(8), 0, dp(8))
        root.addView(status)

        val btnUsage = Button(this)
        btnUsage.text = "1. Allow usage access"
        btnUsage.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        root.addView(btnUsage)

        root.addView(label("Background color"))
        root.addView(paletteRow { color ->
            Prefs.setBgColor(this, color)
            Prefs.setPhotoUri(this, null)
            refresh()
        })

        val btnPhoto = Button(this)
        btnPhoto.text = "Use a photo from the gallery"
        btnPhoto.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "image/*"
            startActivityForResult(i, REQ_PHOTO)
        }
        root.addView(btnPhoto)

        root.addView(label("Digits color"))
        root.addView(paletteRow { color ->
            Prefs.setTextColor(this, color)
            refresh()
        })

        val btnFormat = Button(this)
        val showFormat = {
            btnFormat.text = "Format: " + Renderer.FORMAT_SAMPLES[Prefs.format(this)]
        }
        showFormat()
        btnFormat.setOnClickListener {
            val next = (Prefs.format(this) + 1) % Renderer.FORMAT_SAMPLES.size
            Prefs.setFormat(this, next)
            showFormat()
            refresh()
        }
        root.addView(btnFormat)

        val swSeconds = Switch(this)
        swSeconds.text = "Show seconds"
        swSeconds.isChecked = Prefs.showSeconds(this)
        swSeconds.setOnCheckedChangeListener { _, on ->
            Prefs.setShowSeconds(this, on)
            refresh()
        }
        root.addView(swSeconds)

        val swCaption = Switch(this)
        swCaption.text = "Show the small caption"
        swCaption.isChecked = Prefs.showCaption(this)
        swCaption.setOnCheckedChangeListener { _, on ->
            Prefs.setShowCaption(this, on)
            refresh()
        }
        root.addView(swCaption)

        val swHome = Switch(this)
        swHome.text = "Also set the home screen to a still picture (not with the live wallpaper)"
        swHome.isChecked = Prefs.alsoHome(this)
        swHome.setOnCheckedChangeListener { _, on -> Prefs.setAlsoHome(this, on) }
        root.addView(swHome)

        preview = ImageView(this)
        preview.adjustViewBounds = true
        preview.scaleType = ImageView.ScaleType.FIT_CENTER
        val pp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360))
        pp.setMargins(0, dp(12), 0, dp(12))
        preview.layoutParams = pp
        root.addView(preview)

        val btnApply = Button(this)
        btnApply.text = "2. Apply to lock screen now"
        btnApply.setOnClickListener {
            Thread {
                val ok = try {
                    Renderer.apply(applicationContext)
                    true
                } catch (e: Exception) {
                    false
                }
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (ok) "Wallpaper set. Lock the phone to check." else "Could not set the wallpaper.",
                        Toast.LENGTH_LONG
                    ).show()
                    refresh()
                }
            }.start()
        }
        root.addView(btnApply)

        val swService = Switch(this)
        swService.text = "3. Background helper (lock screen updates and reminders)"
        swService.isChecked = Prefs.serviceEnabled(this)
        swService.setOnCheckedChangeListener { _, on ->
            Prefs.setServiceEnabled(this, on)
            val svc = Intent(this, ScreenOffService::class.java)
            if (on) {
                if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }
                startForegroundService(svc)
            } else {
                stopService(svc)
            }
        }
        root.addView(swService)

        val btnLive = Button(this)
        btnLive.text = "4. Live ticking wallpaper for the home screen"
        btnLive.setOnClickListener {
            val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            i.putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this, LiveWallpaperService::class.java)
            )
            try {
                startActivity(i)
            } catch (e: Exception) {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            }
        }
        root.addView(btnLive)

        root.addView(label("Eye break reminder"))

        val breakLabel = TextView(this)
        breakLabel.textSize = 16f
        val showBreakLabel = {
            breakLabel.text = "Remind me after " + Prefs.breakMinutes(this) + " min of use"
        }
        showBreakLabel()

        val swBreak = Switch(this)
        swBreak.text = "Vibrate to remind me to look into the distance"
        swBreak.isChecked = Prefs.breakEnabled(this)
        swBreak.setOnCheckedChangeListener { _, on ->
            Prefs.setBreakEnabled(this, on)
            if (on) {
                if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                }
                BreakReminder.start(this)
            } else {
                BreakReminder.cancel(this)
            }
        }
        root.addView(swBreak)
        root.addView(breakLabel)

        val breakBar = SeekBar(this)
        breakBar.max = 55
        breakBar.progress = Prefs.breakMinutes(this) - 5
        breakBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                Prefs.setBreakMinutes(this@MainActivity, progress + 5)
                showBreakLabel()
                if (fromUser && Prefs.breakEnabled(this@MainActivity)) {
                    BreakReminder.restart(this@MainActivity)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        root.addView(breakBar)

        val swOverlay = Switch(this)
        swOverlay.text = "Show the full-screen break screen (off = only a vibrating notification)"
        swOverlay.isChecked = Prefs.breakOverlay(this)
        swOverlay.setOnCheckedChangeListener { _, on -> Prefs.setBreakOverlay(this, on) }
        root.addView(swOverlay)

        val secondsLabel = TextView(this)
        secondsLabel.textSize = 16f
        secondsLabel.setPadding(0, dp(12), 0, 0)
        val showSecondsLabel = {
            secondsLabel.text = "Break screen length: " + Prefs.breakSeconds(this) + " s"
        }
        showSecondsLabel()
        root.addView(secondsLabel)

        val secondsBar = SeekBar(this)
        secondsBar.max = 22
        secondsBar.progress = (Prefs.breakSeconds(this) - 10) / 5
        secondsBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                Prefs.setBreakSeconds(this@MainActivity, 10 + progress * 5)
                showSecondsLabel()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        root.addView(secondsBar)

        val btnAccess = Button(this)
        btnAccess.text = "Turn on 'Eye break timer' in Accessibility (most reliable)"
        btnAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        root.addView(btnAccess)

        val btnOverlay = Button(this)
        btnOverlay.text = "Allow display over other apps (for the break screen)"
        btnOverlay.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName))
            )
        }
        root.addView(btnOverlay)

        val btnTest = Button(this)
        btnTest.text = "Test the break screen now"
        btnTest.setOnClickListener {
            if (BreakOverlay.canShow(this)) {
                BreakOverlay.show(this, Prefs.breakSeconds(this))
            } else {
                Toast.makeText(
                    this,
                    "Turn on the accessibility helper or allow display over other apps first.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        root.addView(btnTest)

        val btnBattery = Button(this)
        btnBattery.text = "Battery: set this app to unrestricted"
        btnBattery.setOnClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        root.addView(btnBattery)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun label(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 16f
        t.setPadding(0, dp(12), 0, 0)
        return t
    }

    private fun paletteRow(onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for (col in palette) {
            val b = Button(this)
            b.setBackgroundColor(col)
            val lp = LinearLayout.LayoutParams(0, dp(44), 1f)
            lp.setMargins(dp(2), dp(4), dp(2), dp(4))
            b.layoutParams = lp
            b.setOnClickListener { onPick(col) }
            row.addView(b)
        }
        return row
    }

    private fun refresh() {
        val has = Usage.hasAccess(this)
        val ms = if (has) Usage.screenOnMillis(this) else 0L
        status.text = if (has) {
            "Screen time today: " + Renderer.format(ms, true)
        } else {
            "Usage access is OFF. Tap the first button and allow it."
        }
        status.text = status.text.toString() + "\nAccessibility helper: " +
            if (BreakAccessibilityService.instance != null) "ON"
            else "OFF (turn it on for reliable reminders)"
        preview.setImageBitmap(Renderer.render(this, ms))
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PHOTO && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // Some pickers do not offer a persistable grant; the photo may stop loading later.
            }
            Prefs.setPhotoUri(this, uri.toString())
            refresh()
        }
    }

    companion object {
        private const val REQ_PHOTO = 100
    }
}
