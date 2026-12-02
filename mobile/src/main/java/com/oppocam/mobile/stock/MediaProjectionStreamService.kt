package com.oppocam.mobile.stock

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.oppocam.mobile.wear.WearSyncManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream

/**
 * Foreground service that streams the Stock Oppo Camera viewfinder to the
 * Pixel Watch via MediaProjection at ~12 FPS with low latency.
 */
class MediaProjectionStreamService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var lastFrameSentMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopStreaming()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    startForegroundCompat()
                    startProjection(resultCode, resultData)
                } else {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Viewfinder Stream",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("OppoCam Live Viewfinder")
            .setContentText("Streaming stock camera viewfinder to Pixel Watch")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()

        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
    }

    private fun startProjection(resultCode: Int, resultData: Intent) {
        stopStreaming()

        val mgr = getSystemService(MediaProjectionManager::class.java)
        val projection = mgr.getMediaProjection(resultCode, resultData) ?: run {
            stopSelf()
            return
        }
        mediaProjection = projection

        val dm = resources.displayMetrics
        val scale = 0.28f
        val width = (dm.widthPixels * scale).toInt().coerceAtLeast(240)
        val height = (dm.heightPixels * scale).toInt().coerceAtLeast(360)

        workerThread = HandlerThread("MediaProjectionFrames").apply { start() }
        workerHandler = Handler(workerThread!!.looper)

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopStreaming()
                stopSelf()
            }
        }, workerHandler)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameSentMs < FRAME_INTERVAL_MS) return@setOnImageAvailableListener
                lastFrameSentMs = now

                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width

                val full = Bitmap.createBitmap(
                    width + rowPadding / pixelStride,
                    height,
                    Bitmap.Config.ARGB_8888
                )
                full.copyPixelsFromBuffer(buffer)

                try {
                    val side = minOf(width, height)
                    val left = (width - side) / 2
                    val top = ((height - side) * 0.34f).toInt().coerceIn(0, (height - side).coerceAtLeast(0))
                    val cropped = Bitmap.createBitmap(full, left, top, side, side)
                    val scaled = Bitmap.createScaledBitmap(cropped, 320, 320, true)
                    if (cropped !== full) cropped.recycle()
                    try {
                        val out = ByteArrayOutputStream(16 * 1024)
                        scaled.compress(Bitmap.CompressFormat.JPEG, 58, out)
                        WearSyncManager.offerViewfinderFrame(out.toByteArray())
                    } finally {
                        scaled.recycle()
                    }
                } finally {
                    full.recycle()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Frame capture error", t)
            } finally {
                image.close()
            }
        }, workerHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "OppoCamViewfinder",
            width,
            height,
            dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            workerHandler
        )
        _isStreaming.value = true
    }

    private fun stopStreaming() {
        _isStreaming.value = false
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
    }

    override fun onDestroy() {
        stopStreaming()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MediaProjStream"
        private const val CHANNEL_ID = "oppocam_viewfinder_stream"
        private const val NOTIFICATION_ID = 2001
        private const val FRAME_INTERVAL_MS = 85L // ~12 FPS

        const val ACTION_START = "com.oppocam.mobile.action.START_PROJECTION"
        const val ACTION_STOP = "com.oppocam.mobile.action.STOP_PROJECTION"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private val _isStreaming = MutableStateFlow(false)
        val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, MediaProjectionStreamService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MediaProjectionStreamService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
