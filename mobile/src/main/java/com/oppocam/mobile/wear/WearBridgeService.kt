package com.oppocam.mobile.wear

import android.util.Log
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.oppocam.shared.RemoteCommand
import com.oppocam.shared.WearProtocol

/**
 * Background WearableListenerService that wakes the Oppo companion app whenever
 * the Pixel Watch sends a camera command over Bluetooth/Wi-Fi.
 */
class WearBridgeService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path != WearProtocol.PATH_COMMAND) return
        val command = RemoteCommand.fromJsonBytes(messageEvent.data) ?: return
        Log.d(TAG, "Received watch command: ${command.action}")
        RemoteCameraCoordinator.init(applicationContext)
        RemoteCameraCoordinator.handleCommand(command)
    }

    companion object {
        private const val TAG = "WearBridgeService"
    }
}
