package app.screentimewall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * Live wallpaper for the home screen: draws the screen time and updates it every second
 * while the home screen is visible. Uses the same colors, photo and format as the lock screen.
 */
class LiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = TimeEngine()

    inner class TimeEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var baseMs = 0L
        private var baseElapsed = 0L
        private var background: Bitmap? = null
        private var backgroundKey = ""

        private val ticker = object : Runnable {
            override fun run() {
                if (!visible) return
                drawFrame()
                handler.postDelayed(this, 1000L)
            }
        }

        private fun sync() {
            baseMs = try {
                Usage.screenOnMillis(applicationContext)
            } catch (e: Exception) {
                0L
            }
            baseElapsed = SystemClock.elapsedRealtime()
        }

        private fun currentMs(): Long {
            if (SystemClock.elapsedRealtime() - baseElapsed > 60_000L) sync()
            return baseMs + (SystemClock.elapsedRealtime() - baseElapsed)
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas == null) return
                val w = canvas.width
                val h = canvas.height
                val ctx = applicationContext
                val key = "" + Prefs.bgColor(ctx) + "|" + Prefs.photoUri(ctx) + "|" + w + "x" + h
                var bg = background
                if (bg == null || key != backgroundKey) {
                    bg = Renderer.background(ctx, w, h)
                    background = bg
                    backgroundKey = key
                }
                canvas.drawBitmap(bg, 0f, 0f, null)
                Renderer.drawTime(ctx, canvas, w, h, currentMs())
            } catch (e: Exception) {
                // Skip this frame.
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (e: Exception) {
                        // Surface may already be gone.
                    }
                }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(ticker)
            if (visible) {
                sync()
                handler.post(ticker)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            if (visible) drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(ticker)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(ticker)
            background = null
            super.onDestroy()
        }
    }
}
