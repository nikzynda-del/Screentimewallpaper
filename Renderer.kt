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

    fun format(ms: Long, seconds: Boolean): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (seconds) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", h, m)
    }

    fun render(c: Context, ms: Long): Bitmap {
        val size = screenSize(c)
        val w = size.first
        val h = size.second
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Prefs.bgColor(c))

        val uriStr = Prefs.photoUri(c)
        if (uriStr != null) drawPhoto(c, canvas, Uri.parse(uriStr), w, h)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Prefs.textColor(c)
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER

        val text = format(ms, Prefs.showSeconds(c))
        paint.textSize = w * 0.22f
        val maxW = w * 0.9f
        val tw = paint.measureText(text)
        if (tw > maxW) paint.textSize = paint.textSize * maxW / tw
        val baseline = h * 0.62f
        canvas.drawText(text, w / 2f, baseline, paint)

        val small = Paint(paint)
        small.textSize = w * 0.045f
        small.alpha = 180
        canvas.drawText("screen time today", w / 2f, baseline + w * 0.07f, small)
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
