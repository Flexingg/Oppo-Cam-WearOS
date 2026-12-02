package com.oppocam.mobile.wear

import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.util.Log
import com.oppocam.mobile.camerax.CameraXController
import com.oppocam.mobile.camerax.CameraXRemoteActivity
import com.oppocam.mobile.media.LatestMediaObserver
import com.oppocam.mobile.shizuku.ShizukuHelper
import com.oppocam.mobile.stock.MediaProjectionStreamService
import com.oppocam.mobile.stock.OppoCameraAccessibilityService
import com.oppocam.shared.CameraEngineMode
import com.oppocam.shared.CameraState
import com.oppocam.shared.CaptureMode
import com.oppocam.shared.CommandAction
import com.oppocam.shared.LensFacing
import com.oppocam.shared.RemoteCommand
import com.oppocam.shared.TimerOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Central state machine & command router on the Oppo Find X9 Pro.
 * Coordinates Hybrid Mode:
 * - STOCK_OPPO: Stock Hasselblad Oppo Camera + AccessibilityService + Shizuku screencap / MediaProjection
 * - CAMERAX: Instant zero-popup CameraX live viewfinder & capture
 */
object RemoteCameraCoordinator {
    private const val TAG = "RemoteCamCoordinator"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var appContext: Context
    private var mediaObserver: LatestMediaObserver? = null

    @Volatile
    private var cameraXController: CameraXController? = null

    private var timerJob: Job? = null
    private var shizukuStreamJob: Job? = null

    private val _state = MutableStateFlow(CameraState())
    val state: StateFlow<CameraState> = _state.asStateFlow()

    fun init(context: Context) {
        if (::appContext.isInitialized) {
            refreshCapabilities()
            return
        }
        appContext = context.applicationContext
        WearSyncManager.init(appContext)
        ShizukuHelper.init(appContext)

        mediaObserver = LatestMediaObserver(
            context = appContext,
            scope = scope,
            onNewPhotoThumbnail = { jpeg ->
                WearSyncManager.sendLastPhotoThumbnail(jpeg)
            }
        ).also { it.start() }

        // Mirror capability status flows into CameraState
        scope.launch {
            ShizukuHelper.serviceBound.collect { bound ->
                updateAndSync { it.copy(shizukuReady = bound) }
            }
        }
        scope.launch {
            OppoCameraAccessibilityService.isConnected.collect { connected ->
                updateAndSync { it.copy(accessibilityReady = connected) }
            }
        }
        scope.launch {
            MediaProjectionStreamService.isStreaming.collect { streaming ->
                if (_state.value.engineMode == CameraEngineMode.STOCK_OPPO) {
                    updateAndSync {
                        it.copy(isLiveViewfinderActive = streaming || shizukuStreamJob?.isActive == true)
                    }
                }
            }
        }
        refreshCapabilities()
    }

    fun refreshCapabilities() {
        ShizukuHelper.refreshState()
        WearSyncManager.refreshConnectedWatch()
        updateAndSync {
            it.copy(
                shizukuReady = ShizukuHelper.serviceBound.value,
                accessibilityReady = OppoCameraAccessibilityService.isConnected.value
            )
        }
    }

    fun attachCameraXController(controller: CameraXController) {
        cameraXController = controller
        updateAndSync {
            it.copy(
                engineMode = CameraEngineMode.CAMERAX,
                isCameraOpen = true,
                isLiveViewfinderActive = true,
                statusMessage = "CameraX live"
            )
        }
    }

    fun detachCameraXController(controller: CameraXController?) {
        if (cameraXController === controller) {
            cameraXController = null
            if (_state.value.engineMode == CameraEngineMode.CAMERAX) {
                updateAndSync {
                    it.copy(
                        isCameraOpen = false,
                        isLiveViewfinderActive = false,
                        isRecording = false,
                        statusMessage = "Camera closed"
                    )
                }
                WearSyncManager.closeViewfinderChannel()
            }
        }
    }

    fun onCameraXZoomBounds(minZoom: Float, maxZoom: Float, currentZoom: Float) {
        updateAndSync {
            it.copy(minZoom = minZoom, maxZoom = maxZoom, zoomRatio = currentZoom)
        }
    }

    fun onRecordingStateChanged(isRecording: Boolean) {
        updateAndSync {
            it.copy(
                isRecording = isRecording,
                statusMessage = if (isRecording) "Recording…" else "Ready"
            )
        }
    }

    fun notifyPhotoCaptured() {
        mediaObserver?.sendLatestNow()
    }

    fun handleCommand(command: RemoteCommand) {
        Log.d(TAG, "Handling ${command.action} (float=${command.floatArg}, bool=${command.boolArg}, str=${command.stringArg})")
        when (command.action) {
            CommandAction.REQUEST_STATE -> WearSyncManager.sendState(_state.value)
            CommandAction.LAUNCH_CAMERA -> launchCurrentCamera()
            CommandAction.TRIGGER_SHUTTER -> triggerShutterWithTimer()
            CommandAction.TOGGLE_CAPTURE_MODE -> {
                val next = if (_state.value.captureMode == CaptureMode.PHOTO) {
                    CaptureMode.VIDEO
                } else {
                    CaptureMode.PHOTO
                }
                setCaptureMode(next)
            }
            CommandAction.SET_CAPTURE_MODE -> {
                val target = runCatching { CaptureMode.valueOf(command.stringArg) }
                    .getOrDefault(CaptureMode.PHOTO)
                setCaptureMode(target)
            }
            CommandAction.FLIP_LENS -> flipLens()
            CommandAction.CYCLE_TIMER -> {
                val next = _state.value.timer.next()
                updateAndSync { it.copy(timer = next, statusMessage = "Timer: ${next.label}") }
            }
            CommandAction.SET_TIMER -> {
                val target = runCatching { TimerOption.valueOf(command.stringArg) }
                    .getOrDefault(TimerOption.OFF)
                updateAndSync { it.copy(timer = target, statusMessage = "Timer: ${target.label}") }
            }
            CommandAction.SET_ZOOM -> setZoom(command.floatArg)
            CommandAction.ZOOM_DELTA -> setZoom(_state.value.zoomRatio + command.floatArg)
            CommandAction.SET_ENGINE_MODE -> {
                val mode = runCatching { CameraEngineMode.valueOf(command.stringArg) }
                    .getOrDefault(CameraEngineMode.STOCK_OPPO)
                setEngineMode(mode)
            }
            CommandAction.SET_LIVE_VIEWFINDER -> setLiveViewfinder(command.boolArg)
            CommandAction.REQUEST_LAST_PHOTO -> mediaObserver?.sendLatestNow()
            CommandAction.STOP_SESSION -> stopSession()
        }
    }

    fun setEngineMode(mode: CameraEngineMode) {
        if (_state.value.engineMode == mode) return
        stopShizukuViewfinderStream()
        updateAndSync {
            it.copy(
                engineMode = mode,
                isRecording = false,
                statusMessage = if (mode == CameraEngineMode.STOCK_OPPO) {
                    "Stock Oppo Hasselblad"
                } else {
                    "Instant CameraX"
                }
            )
        }
        launchCurrentCamera()
    }

    fun launchCurrentCamera() {
        when (_state.value.engineMode) {
            CameraEngineMode.STOCK_OPPO -> launchStockOppoCamera()
            CameraEngineMode.CAMERAX -> launchCameraXActivity()
        }
    }

    private fun launchStockOppoCamera() {
        scope.launch {
            var launched = false
            if (ShizukuHelper.serviceBound.value) {
                launched = ShizukuHelper.launchStockOppoCamera()
            }
            if (!launched) {
                val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                runCatching {
                    appContext.startActivity(intent)
                    launched = true
                }
            }
            updateAndSync {
                it.copy(
                    isCameraOpen = launched,
                    statusMessage = if (launched) "Oppo Camera open" else "Tap Launch on phone"
                )
            }
            // If Shizuku is bound and MediaProjection isn't active, auto-start zero-prompt screencap stream!
            if (launched && ShizukuHelper.serviceBound.value && !MediaProjectionStreamService.isStreaming.value) {
                startShizukuViewfinderStream()
            }
        }
    }

    private fun launchCameraXActivity() {
        val intent = Intent(appContext, CameraXRemoteActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        updateAndSync { it.copy(captureMode = mode, statusMessage = mode.name.lowercase().replaceFirstChar { c -> c.uppercase() }) }
        if (_state.value.engineMode == CameraEngineMode.STOCK_OPPO) {
            OppoCameraAccessibilityService.instance?.selectCaptureMode(mode)
        }
    }

    fun flipLens() {
        val next = if (_state.value.lensFacing == LensFacing.BACK) LensFacing.FRONT else LensFacing.BACK
        updateAndSync {
            it.copy(
                lensFacing = next,
                zoomRatio = 1.0f,
                statusMessage = if (next == LensFacing.FRONT) "Front camera" else "Rear camera"
            )
        }
        if (_state.value.engineMode == CameraEngineMode.STOCK_OPPO) {
            OppoCameraAccessibilityService.instance?.clickFlipCamera()
        }
    }

    private fun setZoom(requested: Float) {
        val current = _state.value
        val clamped = requested.coerceIn(current.minZoom, current.maxZoom)
        val rounded = (clamped * 10f).toInt() / 10f
        if (_state.value.engineMode == CameraEngineMode.CAMERAX) {
            val applied = cameraXController?.setZoom(rounded) ?: rounded
            updateAndSync { it.copy(zoomRatio = applied) }
        } else {
            OppoCameraAccessibilityService.instance?.setZoomTarget(rounded, current.zoomRatio)
            updateAndSync { it.copy(zoomRatio = rounded) }
        }
    }

    private fun triggerShutterWithTimer() {
        // Cancel existing countdown if tapped again
        if (timerJob?.isActive == true) {
            timerJob?.cancel()
            updateAndSync { it.copy(countdownSeconds = 0, statusMessage = "Cancelled") }
            return
        }

        val current = _state.value
        val delaySec = if (current.isRecording) 0 else current.timer.seconds

        if (delaySec <= 0) {
            executeImmediateShutter()
        } else {
            timerJob = scope.launch {
                for (sec in delaySec downTo 1) {
                    updateAndSync { it.copy(countdownSeconds = sec, statusMessage = "Shooting in ${sec}s") }
                    delay(1000L)
                }
                updateAndSync { it.copy(countdownSeconds = 0) }
                executeImmediateShutter()
            }
        }
    }

    private fun executeImmediateShutter() {
        val current = _state.value
        if (current.engineMode == CameraEngineMode.CAMERAX) {
            val ctrl = cameraXController
            if (ctrl == null) {
                launchCameraXActivity()
                return
            }
            if (current.captureMode == CaptureMode.VIDEO) {
                ctrl.toggleVideoRecording()
            } else {
                ctrl.takePhoto()
                updateAndSync { it.copy(statusMessage = "Photo captured") }
            }
        } else {
            // Stock Oppo Camera: prefer Accessibility shutter, fallback to Shizuku Volume Down
            scope.launch {
                val clicked = OppoCameraAccessibilityService.instance?.clickShutter() == true
                val ok = if (clicked) true else ShizukuHelper.triggerVolumeShutter()
                if (current.captureMode == CaptureMode.VIDEO && ok) {
                    updateAndSync {
                        it.copy(
                            isRecording = !it.isRecording,
                            statusMessage = if (!it.isRecording) "Recording…" else "Saved video"
                        )
                    }
                } else {
                    updateAndSync {
                        it.copy(statusMessage = if (ok) "Shutter fired" else "Enable Accessibility or Shizuku")
                    }
                }
            }
        }
    }

    fun setLiveViewfinder(enabled: Boolean) {
        if (!enabled) {
            stopShizukuViewfinderStream()
            MediaProjectionStreamService.stop(appContext)
            cameraXController?.isStreamingEnabled = false
            WearSyncManager.closeViewfinderChannel()
            updateAndSync { it.copy(isLiveViewfinderActive = false, statusMessage = "Preview paused") }
            return
        }

        if (_state.value.engineMode == CameraEngineMode.CAMERAX) {
            cameraXController?.isStreamingEnabled = true
            updateAndSync { it.copy(isLiveViewfinderActive = true, statusMessage = "Live preview on") }
        } else {
            if (ShizukuHelper.serviceBound.value && !MediaProjectionStreamService.isStreaming.value) {
                startShizukuViewfinderStream()
            } else if (!MediaProjectionStreamService.isStreaming.value) {
                updateAndSync { it.copy(statusMessage = "Start Live Stream on phone or enable Shizuku") }
            }
        }
    }

    /**
     * Zero-popup live viewfinder for Stock Oppo Camera using Shizuku's privileged screencap.
     */
    fun startShizukuViewfinderStream() {
        if (shizukuStreamJob?.isActive == true) return
        if (!ShizukuHelper.serviceBound.value) return

        updateAndSync { it.copy(isLiveViewfinderActive = true, statusMessage = "Live via Shizuku") }
        shizukuStreamJob = scope.launch(Dispatchers.IO) {
            while (isActive && _state.value.engineMode == CameraEngineMode.STOCK_OPPO) {
                if (MediaProjectionStreamService.isStreaming.value) break
                val jpeg = ShizukuHelper.captureViewfinderJpeg(targetSizePx = 300, jpegQuality = 52)
                if (jpeg != null && jpeg.isNotEmpty()) {
                    WearSyncManager.offerViewfinderFrame(jpeg)
                }
                delay(140L) // ~5-7 FPS smooth & light on battery via Shizuku screencap
            }
        }
    }

    fun stopShizukuViewfinderStream() {
        shizukuStreamJob?.cancel()
        shizukuStreamJob = null
    }

    private fun stopSession() {
        timerJob?.cancel()
        stopShizukuViewfinderStream()
        MediaProjectionStreamService.stop(appContext)
        WearSyncManager.closeViewfinderChannel()
        updateAndSync {
            it.copy(
                isLiveViewfinderActive = false,
                countdownSeconds = 0,
                statusMessage = "Session paused"
            )
        }
    }

    private fun updateAndSync(transform: (CameraState) -> CameraState) {
        val updated = _state.updateAndGet(transform)
        WearSyncManager.sendState(updated)
    }
}
