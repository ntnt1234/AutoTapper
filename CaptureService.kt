package com.example.autotapper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * שירות רקע: לוכד את המסך (MediaProjection), מזהה ריבועים לבנים וזהובים
 * ומעביר את המיקומים ל-TapService שלוחץ עליהם. אדום - מתעלמים.
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "stop"
        private const val CHANNEL = "autotapper"
        private const val TAG = "AutoTapper"
        @Volatile var running = false
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null

    private var sw = 0
    private var sh = 0
    private var realW = 0
    private var realH = 0
    private lateinit var cls: ByteArray
    private lateinit var stack: IntArray

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY

        startAsForeground()

        val code = intent.getIntExtra(EXTRA_CODE, 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        projection = proj

        thread = HandlerThread("capture").also { it.start() }
        val handler = Handler(thread!!.looper)

        // חובה באנדרואיד 14+: לרשום callback לפני יצירת VirtualDisplay
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        setupScreenSize()
        reader = ImageReader.newInstance(sw, sh, PixelFormat.RGBA_8888, 2)
        display = proj.createVirtualDisplay(
            "autotapper", sw, sh, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
        reader!!.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try { process(img) } catch (e: Exception) { Log.e(TAG, "process", e) } finally { img.close() }
        }, handler)

        running = true
        return START_NOT_STICKY
    }

    private fun setupScreenSize() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            realW = b.width(); realH = b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            realW = m.widthPixels; realH = m.heightPixels
        }
        sw = realW / Config.DOWNSCALE
        sh = realH / Config.DOWNSCALE
        cls = ByteArray(sw * sh)
        stack = IntArray(sw * sh)
    }

    private fun process(img: Image) {
        val tapper = TapService.instance ?: return
        if (TapService.busy) return

        val plane = img.planes[0]
        val buf = plane.buffer
        val rs = plane.rowStride
        val ps = plane.pixelStride
        val w = sw
        val h = sh
        val top = (h * Config.IGNORE_TOP_FRAC).toInt()

        java.util.Arrays.fill(cls, 0)

        // 1) סיווג פיקסלים: 1 = לבן, 2 = זהב, 0 = אחר (כולל אדום)
        for (y in top until h) {
            var idx = y * rs
            val row = y * w
            for (x in 0 until w) {
                val r = buf.get(idx).toInt() and 0xFF
                val g = buf.get(idx + 1).toInt() and 0xFF
                val b = buf.get(idx + 2).toInt() and 0xFF
                idx += ps
                if (r >= Config.WHITE_MIN && g >= Config.WHITE_MIN && b >= Config.WHITE_MIN) {
                    cls[row + x] = 1
                } else if (r >= Config.GOLD_R_MIN && g in Config.GOLD_G_MIN..Config.GOLD_G_MAX &&
                    b <= Config.GOLD_B_MAX && r - b >= 110) {
                    cls[row + x] = 2
                }
            }
        }

        // 2) מציאת "כתמים" מחוברים וסינון לפי גודל וצורה
        val minS = maxOf(3, (w * Config.MIN_SIZE_FRAC).toInt())
        val maxS = (w * Config.MAX_SIZE_FRAC).toInt()
        val scaleX = realW.toFloat() / sw
        val scaleY = realH.toFloat() / sh
        val found = ArrayList<PointF>()

        for (start in top * w until w * h) {
            val c = cls[start]
            if (c.toInt() == 0) continue

            var sp = 0
            stack[sp++] = start
            cls[start] = 0
            var minX = w; var maxX = 0; var minY = h; var maxY = 0; var count = 0

            while (sp > 0) {
                val p = stack[--sp]
                val px = p % w
                val py = p / w
                count++
                if (px < minX) minX = px
                if (px > maxX) maxX = px
                if (py < minY) minY = py
                if (py > maxY) maxY = py

                if (px > 0 && cls[p - 1] == c) { cls[p - 1] = 0; stack[sp++] = p - 1 }
                if (px < w - 1 && cls[p + 1] == c) { cls[p + 1] = 0; stack[sp++] = p + 1 }
                if (py > 0 && cls[p - w] == c) { cls[p - w] = 0; stack[sp++] = p - w }
                if (py < h - 1 && cls[p + w] == c) { cls[p + w] = 0; stack[sp++] = p + w }
            }

            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw < minS || bh < minS || bw > maxS || bh > maxS) continue
            val fill = count.toFloat() / (bw * bh)
            val ratio = bw.toFloat() / bh
            if (fill < Config.MIN_FILL || ratio < 0.4f || ratio > 2.5f) continue

            val cx = (minX + maxX + 1) / 2f * scaleX
            val cy = (minY + maxY + 1) / 2f * scaleY + Config.LEAD_Y_FRAC * realH
            found.add(PointF(cx, cy.coerceAtMost(realH - 1f)))
        }

        if (found.isEmpty()) return

        // הכי נמוכים קודם (הכי קרובים להיעלם)
        found.sortByDescending { it.y }
        tapper.tap(found)
    }

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "AutoTapper", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("הבוט פועל")
            .setContentText("לחץ כדי לעצור")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(stopIntent)
            .addAction(android.R.drawable.ic_delete, "עצור", stopIntent)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    override fun onDestroy() {
        running = false
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()
        super.onDestroy()
    }
}
