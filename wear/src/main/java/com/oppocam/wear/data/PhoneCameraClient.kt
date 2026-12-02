package com.oppocam.wear.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.oppocam.shared.CameraEngineMode
import com.oppocam.shared.CameraState
import com.oppocam.shared.CaptureMode
import com.oppocam.shared.CommandAction
import com.oppocam.shared.FramePacket
import com.oppocam.shared.ProtocolJson
import com.oppocam.shared.RemoteCommand
import com.oppocam.shared.TimerOption
import com.oppocam.shared.WearProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Wearable Data Layer client on Pixel Watch 5 communicating with the Oppo Find X9 Pro.
 * Receives live viewfinder JPEG streams over ChannelClient, state syncs over DataClient/MessageClient,
 * and post-shot thumbnails over MessageClient.
 */
class PhoneCameraClient(context: Context) :
    MessageClient.OnMessageReceivedListener,
    DataClient.OnDataChangedListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val messageClient = Wearable.getMessageClient(appContext)
    private val dataClient = Wearable.getDataClient(appContext)
    private val channelClient = Wearable.getChannelClient(appContext)
    private val nodeClient = Wearable.getNodeClient(appContext)

    private val _phoneNodeId = MutableStateFlow<String?>(null)
    val phoneNodeId: StateFlow<String?> = _phoneNodeId.asStateFlow()

    private val _phoneName = MutableStateFlow<String?>(null)
    val phoneName: StateFlow<String?> = _phoneName.asStateFlow()

    private val _cameraState = MutableStateFlow(CameraState())
    val cameraState: StateFlow<CameraState> = _cameraState.asStateFlow()

    private val _viewfinderFrame = MutableStateFlow<ImageBitmap?>(null)
    val viewfinderFrame: StateFlow<ImageBitmap?> = _viewfinderFrame.asStateFlow()

    private val _lastPhoto = MutableStateFlow<ImageBitmap?>(null)
    val lastPhoto: StateFlow<ImageBitmap?> = _lastPhoto.asStateFlow()

    private var streamReaderJob: Job? = null

    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            if (channel.path == WearProtocol.PATH_VIEWFINDER_STREAM) {
                startReadingViewfinderChannel(channel)
            }
        }

        override fun onChannelClosed(
            channel: ChannelClient.Channel,
            closeReason: Int,
            appSpecificErrorCode: Int
        ) {
            if (channel.path == WearProtocol.PATH_VIEWFINDER_STREAM) {
                streamReaderJob?.cancel()
            }
        }
    }

    fun start() {
        messageClient.addListener(this)
        dataClient.addListener(this)
        channelClient.registerChannelCallback(channelCallback)
        connectAndLaunch()
    }

    fun stop() {
        sendCommand(RemoteCommand(CommandAction.STOP_SESSION))
        streamReaderJob?.cancel()
        messageClient.removeListener(this)
        dataClient.removeListener(this)
        channelClient.unregisterChannelCallback(channelCallback)
    }

    fun connectAndLaunch() {
        scope.launch {
            val nodes = runCatching { nodeClient.connectedNodes.await() }.getOrDefault(emptyList())
            val node = nodes.firstOrNull()
            _phoneNodeId.value = node?.id
            _phoneName.value = node?.displayName
            if (node != null) {
                sendCommandInternal(node.id, RemoteCommand(CommandAction.REQUEST_STATE))
                sendCommandInternal(node.id, RemoteCommand(CommandAction.LAUNCH_CAMERA))
            }
        }
    }

    fun triggerShutter() = sendCommand(RemoteCommand(CommandAction.TRIGGER_SHUTTER))

    fun toggleCaptureMode() = sendCommand(RemoteCommand(CommandAction.TOGGLE_CAPTURE_MODE))

    fun setCaptureMode(mode: CaptureMode) =
        sendCommand(RemoteCommand(CommandAction.SET_CAPTURE_MODE, stringArg = mode.name))

    fun flipLens() = sendCommand(RemoteCommand(CommandAction.FLIP_LENS))

    fun cycleTimer() = sendCommand(RemoteCommand(CommandAction.CYCLE_TIMER))

    fun setTimer(timer: TimerOption) =
        sendCommand(RemoteCommand(CommandAction.SET_TIMER, stringArg = timer.name))

    fun setZoom(ratio: Float) =
        sendCommand(RemoteCommand(CommandAction.SET_ZOOM, floatArg = ratio))

    fun setEngineMode(mode: CameraEngineMode) =
        sendCommand(RemoteCommand(CommandAction.SET_ENGINE_MODE, stringArg = mode.name))

    fun setLiveViewfinder(enabled: Boolean) =
        sendCommand(RemoteCommand(CommandAction.SET_LIVE_VIEWFINDER, boolArg = enabled))

    fun requestLastPhoto() = sendCommand(RemoteCommand(CommandAction.REQUEST_LAST_PHOTO))

    fun launchCamera() = sendCommand(RemoteCommand(CommandAction.LAUNCH_CAMERA))

    private fun sendCommand(command: RemoteCommand) {
        scope.launch {
            val nodeId = _phoneNodeId.value ?: run {
                val nodes = runCatching { nodeClient.connectedNodes.await() }.getOrDefault(emptyList())
                val first = nodes.firstOrNull()
                _phoneNodeId.value = first?.id
                _phoneName.value = first?.displayName
                first?.id
            } ?: return@launch

            sendCommandInternal(nodeId, command)
        }
    }

    private suspend fun sendCommandInternal(nodeId: String, command: RemoteCommand) {
        runCatching {
            messageClient.sendMessage(nodeId, WearProtocol.PATH_COMMAND, command.toJsonBytes()).await()
        }.onFailure {
            Log.w(TAG, "Failed to send ${command.action}", it)
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            WearProtocol.PATH_STATE -> {
                CameraState.fromJsonBytes(event.data)?.let { _cameraState.value = it }
            }
            WearProtocol.PATH_LAST_PHOTO -> {
                scope.launch {
                    val bmp = BitmapFactory.decodeByteArray(event.data, 0, event.data.size)
                    if (bmp != null) {
                        _lastPhoto.value = bmp.asImageBitmap()
                    }
                }
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearProtocol.PATH_STATE) {
                val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                val json = dataMap.getString(WearProtocol.KEY_STATE_JSON) ?: continue
                runCatching {
                    ProtocolJson.decodeFromString<CameraState>(json)
                }.getOrNull()?.let { _cameraState.value = it }
            }
        }
    }

    private fun startReadingViewfinderChannel(channel: ChannelClient.Channel) {
        streamReaderJob?.cancel()
        streamReaderJob = scope.launch {
            runCatching {
                val input = channelClient.getInputStream(channel).await()
                input.use { stream ->
                    while (true) {
                        val jpeg = FramePacket.readFrame(stream) ?: break
                        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                        if (bmp != null) {
                            _viewfinderFrame.value = bmp.asImageBitmap()
                        }
                    }
                }
            }.onFailure {
                Log.d(TAG, "Viewfinder stream ended: ${it.message}")
            }
        }
    }

    companion object {
        private const val TAG = "PhoneCameraClient"
    }
}
