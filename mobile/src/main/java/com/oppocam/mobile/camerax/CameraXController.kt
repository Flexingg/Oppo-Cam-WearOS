package com.oppocam.mobile.camerax

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.oppocam.shared.LensFacing
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Full CameraX 1.5 engine for zero-popup live viewfinder streaming to the Pixel Watch 5,
 * photo/video capture, logical multi-lens zoom (0.6x–10x on Find X9 Pro), and lens flip.
 */
class CameraXController(
    private val context: Context,
    private val onFrameJpeg: (ByteArray) -> Unit,
    private val onZoomRangeChanged: (minZoom: Float, maxZoom: Float, currentZoom: Float) -> Unit,
    private val onRecordingChanged: (Boolean) -> Unit,
    private val onPhotoSaved: (ByteArray?) -> Unit
) {
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var lastFrameSentMs = 0L

    @Volatile
    var isStreamingEnabled: Boolean = true

    fun bind(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView?,
        lensFacing: LensFacing,
        initialZoom: Float = 1.0f
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            cameraProvider = provider
            bindUseCases(provider, lifecycleOwner, previewView, lensFacing, initialZoom)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView?,
        lensFacing: LensFacing,
        initialZoom: Float
    ) {
        provider.unbindAll()

        val selector = if (lensFacing == LensFacing.FRONT) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val preview = Preview.Builder().build().also { p ->
            previewView?.let { p.surfaceProvider = it.surfaceProvider }
        }

        val imgCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        imageCapture = imgCapture

        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.FHD))
            .build()
        val vidCapture = VideoCapture.withOutput(recorder)
        videoCapture = vidCapture

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { ia ->
                ia.setAnalyzer(analysisExecutor) { proxy ->
                    processAnalysisFrame(proxy, mirror = lensFacing == LensFacing.FRONT)
                }
            }

        try {
            val bound = provider.bindToLifecycle(
                lifecycleOwner,
                selector,
                preview,
                imgCapture,
                vidCapture,
                analysis
            )
            camera = bound

            val zs = bound.cameraInfo.zoomState.value
            val minZ = zs?.minZoomRatio ?: 0.6f
            val maxZ = (zs?.maxZoomRatio ?: 10f).coerceAtMost(20f)
            val clamped = initialZoom.coerceIn(minZ, maxZ)
            bound.cameraControl.setZoomRatio(clamped)
            onZoomRangeChanged(minZ, maxZ, clamped)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to bind CameraX use cases", t)
        }
    }

    private fun processAnalysisFrame(proxy: ImageProxy, mirror: Boolean) {
        try {
            if (!isStreamingEnabled) return
            val now = System.currentTimeMillis()
            if (now - lastFrameSentMs < FRAME_INTERVAL_MS) return
            lastFrameSentMs = now

            val bitmap = proxy.toBitmap()
            val rotation = proxy.imageInfo.rotationDegrees
            val matrix = Matrix().apply {
                if (rotation != 0) postRotate(rotation.toFloat())
                if (mirror) postScale(-1f, 1f)
            }
            val oriented = if (rotation != 0 || mirror) {
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            } else {
                bitmap
            }
            if (oriented !== bitmap) bitmap.recycle()

            try {
                val side = minOf(oriented.width, oriented.height)
                val left = (oriented.width - side) / 2
                val top = (oriented.height - side) / 2
                val square = Bitmap.createBitmap(oriented, left, top, side, side)
                val scaled = Bitmap.createScaledBitmap(square, 320, 320, true)
                if (square !== oriented) square.recycle()
                try {
                    val out = ByteArrayOutputStream(16 * 1024)
                    scaled.compress(Bitmap.CompressFormat.JPEG, 58, out)
                    onFrameJpeg(out.toByteArray())
                } finally {
                    scaled.recycle()
                }
            } finally {
                oriented.recycle()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Analysis frame error", t)
        } finally {
            proxy.close()
        }
    }

    fun setZoom(ratio: Float): Float {
        val cam = camera ?: return ratio
        val zs = cam.cameraInfo.zoomState.value
        val minZ = zs?.minZoomRatio ?: 0.6f
        val maxZ = (zs?.maxZoomRatio ?: 10f).coerceAtMost(20f)
        val clamped = ratio.coerceIn(minZ, maxZ)
        cam.cameraControl.setZoomRatio(clamped)
        return clamped
    }

    fun takePhoto() {
        val capture = imageCapture ?: return
        val name = "OppoCam_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/OppoCam")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ).build()

        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    Log.d(TAG, "Photo saved: ${outputFileResults.savedUri}")
                    onPhotoSaved(null)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed", exception)
                }
            }
        )
    }

    fun toggleVideoRecording() {
        val current = activeRecording
        if (current != null) {
            current.stop()
            activeRecording = null
            onRecordingChanged(false)
            return
        }

        val capture = videoCapture ?: return
        val name = "OppoCam_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/OppoCam")
        }
        val outputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var pending = capture.output.prepareRecording(context, outputOptions)
        if (hasAudio) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> onRecordingChanged(true)
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    onRecordingChanged(false)
                }
            }
        }
    }

    fun release() {
        activeRecording?.stop()
        activeRecording = null
        cameraProvider?.unbindAll()
        camera = null
        analysisExecutor.shutdown()
    }

    companion object {
        private const val TAG = "CameraXController"
        private const val FRAME_INTERVAL_MS = 75L // ~13 FPS
    }
}
