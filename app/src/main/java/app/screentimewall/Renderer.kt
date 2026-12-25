package app.screentimewall

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import java.util.Locale

/** Draws the screen time on the chosen background and sets it as wallpaper. */
object Renderer {

    /** Names shown on the format button, in the same order as [lines]. */
    val FORMAT_SAMPLES = listOf(
        "3:12:45",
        "03:12:45",
        "3h 12m 45s",
        "3 h 12 min 45 s",
        "192 min",
        "3 / 12 / 45  (three lines)",
        "3h / 12min / 45s  (three lines)"
    )

    @Suppress("DEPRECATION")
    fun screenSize(c: Context): Pair<Int, Int> {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        var w: Int
        var h: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            w = b.width()
            h = b.height()
        } else {
            val m = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(m)
            w = m.widthPixels
            h = m.heightPixels
        }
        if (w > h) {
            val t = w
            w = h
            h = t
        }
        return Pair(w, h)
    }

    /** The text rows for the chosen format (one row, or three for the stacked styles). */
    fun lines(ms: Long, fmt: Int, seconds: Boolean): List<String> {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val minutes = total / 60
        val us = Locale.US
        return when (fmt) {
            1 -> listOf(
                if (seconds) String.format(us, "%02d:%02d:%02d", h, m, s)
                else String.format(us, "%02d:%02d", h, m)
            )
            2 -> listOf(if (seconds) "${h}h ${m}m ${s}s" else "${h}h ${m}m")
            3 -> listOf(if (seconds) "$h h $m min $s s" else "$h h $m min")
            4 -> listOf("$minutes min")
            5 -> if (seconds) listOf("$h", "$m", "$s") else listOf("$h", "$m")
            6 -> if (seconds) listOf("${h}h", "${m}min", "${s}s") else listOf("${h}h", "${m}min")
            else -> listOf(
                if (seconds) String.format(us, "%d:%02d:%02d", h, m, s)
                else String.format(us, "%d:%02d", h, m)
            )
        }
    }

    /** Single-line text used in the app's status line. */
    fun format(ms: Long, seconds: Boolean): String = lines(ms, 0, seconds)[0]

    /** The wallpaper without any text: solid color, or a cropped photo. */
    fun background(c: Context, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Prefs.bgColor(c))
        val uriStr = Prefs.photoUri(c)
        if (uriStr != null) drawPhoto(c, canvas, Uri.parse(uriStr), w, h)
        return bmp
    }

    /** Draws the time text (and optional caption) on top of whatever is on the canvas. */
    fun drawTime(c: Context, canvas: Canvas, w: Int, h: Int, ms: Long) {
        val rows = lines(ms, Prefs.format(c), Prefs.showSeconds(c))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Prefs.textColor(c)
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER

        var size = if (rows.size > 1) w * 0.2f else w * 0.22f
        paint.textSize = size
        var widest = 0f
        for (r in rows) widest = maxOf(widest, paint.measureText(r))
        val maxW = w * 0.9f
        if (widest > maxW) {
            size = size * maxW / widest
            paint.textSize = size
        }

        val lineH = size * 1.1f
        val total = lineH * rows.size
        val centerY = h * 0.6f
        var y = centerY - total / 2f + size * 0.9f
        for (r in rows) {
            canvas.drawText(r, w / 2f, y, paint)
            y += lineH
        }

        if (Prefs.showCaption(c)) {
            val small = Paint(paint)
            small.textSize = w * 0.045f
            small.alpha = 180
            canvas.drawText("screen time today", w / 2f, centerY + total / 2f + w * 0.07f, small)
        }
    }

    fun render(c: Context, ms: Long): Bitmap {
        val size = screenSize(c)
        val bmp = background(c, size.first, size.second)
        drawTime(c, Canvas(bmp), size.first, size.second, ms)
        return bmp
    }

    private fun drawPhoto(c: Context, canvas: Canvas, uri: Uri, w: Int, h: Int) {
        try {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= minOf(w, h)) sample *= 2
            val real = BitmapFactory.Options()
            real.inSampleSize = sample
            var photo = c.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, real)
            } ?: return

            val rotation = c.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f
                    3 -> 180f
                    8 -> 270f
                    else -> 0f
                }
            } ?: 0f
            if (rotation != 0f) {
                val m = Matrix()
                m.postRotate(rotation)
                photo = Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, m, true)
            }

            val scale = maxOf(w / photo.width.toFloat(), h / photo.height.toFloat())
            val dw = photo.width * scale
            val dh = photo.height * scale
            val left = (w - dw) / 2f
            val top = (h - dh) / 2f
            canvas.drawBitmap(photo, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        } catch (e: Exception) {
            // Keep the plain background color if the photo cannot be read.
        }
    }

    /** Renders today's screen time and sets it as the lock screen wallpaper. */
    fun apply(c: Context): Bitmap {
        val bmp = render(c, Usage.screenOnMillis(c))
        val wm = WallpaperManager.getInstance(c)
        val flags = if (Prefs.alsoHome(c)) {
            WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM
        } else {
            WallpaperManager.FLAG_LOCK
        }
        wm.setBitmap(bmp, null, true, flags)
        return bmp
    }
}
