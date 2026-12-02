package com.oppocam.mobile.wear

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.oppocam.shared.CameraState
import com.oppocam.shared.FramePacket
import com.oppocam.shared.WearProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.OutputStream

/**
 * Manages outbound Wearable Data Layer communication from Oppo Find X9 Pro -> Pixel Watch 5:
 * - State updates via DataClient + MessageClient
 * - Post-shot photo thumbnails via MessageClient
 * - Continuous live viewfinder JPEG stream via ChannelClient
 */
object WearSyncManager {
    private const val TAG = "WearSyncManager"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var appContext: Context

    private val frameQueue = Channel<ByteArray>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val _connectedWatchName = MutableStateFlow<String?>(null)
    val connectedWatchName: StateFlow<String?> = _connectedWatchName.asStateFlow()

    @Volatile
    private var activeChannel: ChannelClient.Channel? = null

    @Volatile
    private var activeStream: OutputStream? = null

    @Volatile
    private var streamLoopStarted = false

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        refreshConnectedWatch()
        startStreamWriterLoop()
    }

    fun refreshConnectedWatch() {
        if (!::appContext.isInitialized) return
        scope.launch {
            val nodes = runCatching {
                Wearable.getNodeClient(appContext).connectedNodes.await()
            }.getOrDefault(emptyList())
            _connectedWatchName.value = nodes.firstOrNull()?.displayName
        }
    }

    fun sendState(state: CameraState) {
        if (!::appContext.isInitialized) return
        scope.launch {
            val jsonBytes = state.toJsonBytes()
            runCatching {
                val putReq = PutDataMapRequest.create(WearProtocol.PATH_STATE).apply {
                    dataMap.putString(WearProtocol.KEY_STATE_JSON, jsonBytes.decodeToString())
                    dataMap.putLong("ts", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(appContext).putDataItem(putReq).await()
            }

            val nodes = runCatching {
                Wearable.getNodeClient(appContext).connectedNodes.await()
            }.getOrDefault(emptyList())

            nodes.forEach { node ->
                runCatching {
                    Wearable.getMessageClient(appContext)
                        .sendMessage(node.id, WearProtocol.PATH_STATE, jsonBytes)
                        .await()
                }
            }
        }
    }

    fun sendLastPhotoThumbnail(jpegBytes: ByteArray) {
        if (!::appContext.isInitialized || jpegBytes.isEmpty()) return
        scope.launch {
            val nodes = runCatching {
                Wearable.getNodeClient(appContext).connectedNodes.await()
            }.getOrDefault(emptyList())
            nodes.forEach { node ->
                runCatching {
                    Wearable.getMessageClient(appContext)
                        .sendMessage(node.id, WearProtocol.PATH_LAST_PHOTO, jpegBytes)
                        .await()
                }.onFailure {
                    Log.w(TAG, "Failed to send thumbnail", it)
                }
            }
        }
    }

    fun offerViewfinderFrame(jpegBytes: ByteArray) {
        frameQueue.trySend(jpegBytes)
    }

    fun closeViewfinderChannel() {
        scope.launch {
            closeStreamInternal()
        }
    }

    private fun startStreamWriterLoop() {
        if (streamLoopStarted) return
        streamLoopStarted = true
        scope.launch {
            for (frame in frameQueue) {
                val out = ensureOpenStream() ?: continue
                try {
                    FramePacket.writeFrame(out, frame)
                } catch (t: Throwable) {
                    Log.w(TAG, "Viewfinder stream write failed, resetting channel", t)
                    closeStreamInternal()
                }
            }
        }
    }

    private suspend fun ensureOpenStream(): OutputStream? {
        activeStream?.let { return it }
        if (!::appContext.isInitialized) return null

        val nodes = runCatching {
            Wearable.getNodeClient(appContext).connectedNodes.await()
        }.getOrDefault(emptyList())
        val node = nodes.firstOrNull() ?: return null
        _connectedWatchName.value = node.displayName

        return runCatching {
            val channelClient = Wearable.getChannelClient(appContext)
            val ch = channelClient.openChannel(node.id, WearProtocol.PATH_VIEWFINDER_STREAM).await()
            val out = channelClient.getOutputStream(ch).await()
            activeChannel = ch
            activeStream = out
            Log.d(TAG, "Opened viewfinder stream channel to ${node.displayName}")
            out
        }.onFailure {
            Log.w(TAG, "Could not open viewfinder channel", it)
        }.getOrNull()
    }

    private suspend fun closeStreamInternal() {
        runCatching { activeStream?.close() }
        activeStream = null
        val ch = activeChannel
        activeChannel = null
        if (ch != null && ::appContext.isInitialized) {
            runCatching {
                Wearable.getChannelClient(appContext).close(ch).await()
            }
        }
    }
}
