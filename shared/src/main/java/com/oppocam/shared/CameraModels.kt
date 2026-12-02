package com.oppocam.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class CameraEngineMode {
    STOCK_OPPO,
    CAMERAX
}

@Serializable
enum class CaptureMode {
    PHOTO,
    VIDEO
}

@Serializable
enum class TimerOption(val seconds: Int, val label: String) {
    OFF(0, "Off"),
    THREE_SEC(3, "3s"),
    TEN_SEC(10, "10s");

    fun next(): TimerOption = when (this) {
        OFF -> THREE_SEC
        THREE_SEC -> TEN_SEC
        TEN_SEC -> OFF
    }
}

@Serializable
enum class LensFacing {
    BACK,
    FRONT
}

@Serializable
data class CameraState(
    val engineMode: CameraEngineMode = CameraEngineMode.STOCK_OPPO,
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val timer: TimerOption = TimerOption.OFF,
    val lensFacing: LensFacing = LensFacing.BACK,
    val zoomRatio: Float = 1.0f,
    val minZoom: Float = 0.6f,
    val maxZoom: Float = 10.0f,
    val isRecording: Boolean = false,
    val isLiveViewfinderActive: Boolean = false,
    val isCameraOpen: Boolean = false,
    val countdownSeconds: Int = 0,
    val shizukuReady: Boolean = false,
    val accessibilityReady: Boolean = false,
    val statusMessage: String = "Ready"
) {
    fun toJsonBytes(): ByteArray = ProtocolJson.encodeToString(this).encodeToByteArray()

    companion object {
        fun fromJsonBytes(bytes: ByteArray): CameraState? = runCatching {
            ProtocolJson.decodeFromString<CameraState>(bytes.decodeToString())
        }.getOrNull()
    }
}

@Serializable
enum class CommandAction {
    LAUNCH_CAMERA,
    TRIGGER_SHUTTER,
    TOGGLE_CAPTURE_MODE,
    SET_CAPTURE_MODE,
    FLIP_LENS,
    CYCLE_TIMER,
    SET_TIMER,
    SET_ZOOM,
    ZOOM_DELTA,
    SET_ENGINE_MODE,
    SET_LIVE_VIEWFINDER,
    REQUEST_STATE,
    REQUEST_LAST_PHOTO,
    STOP_SESSION
}

@Serializable
data class RemoteCommand(
    val action: CommandAction,
    val floatArg: Float = 0f,
    val boolArg: Boolean = false,
    val stringArg: String = ""
) {
    fun toJsonBytes(): ByteArray = ProtocolJson.encodeToString(this).encodeToByteArray()

    companion object {
        fun fromJsonBytes(bytes: ByteArray): RemoteCommand? = runCatching {
            ProtocolJson.decodeFromString<RemoteCommand>(bytes.decodeToString())
        }.getOrNull()
    }
}

val ProtocolJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
