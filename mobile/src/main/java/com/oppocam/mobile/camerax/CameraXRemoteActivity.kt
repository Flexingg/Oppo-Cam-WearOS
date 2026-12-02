package com.oppocam.mobile.camerax

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.oppocam.mobile.theme.OppoCamMobileTheme
import com.oppocam.mobile.wear.RemoteCameraCoordinator
import com.oppocam.mobile.wear.WearSyncManager
import com.oppocam.shared.CaptureMode
import java.util.Locale

/**
 * Full-screen CameraX activity launched automatically when the Pixel Watch
 * uses Instant CameraX mode. Streams live viewfinder frames directly to the watch.
 */
class CameraXRemoteActivity : ComponentActivity() {

    private var controller: CameraXController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val ctrl = CameraXController(
            context = this,
            onFrameJpeg = { WearSyncManager.offerViewfinderFrame(it) },
            onZoomRangeChanged = { minZ, maxZ, cur ->
                RemoteCameraCoordinator.onCameraXZoomBounds(minZ, maxZ, cur)
            },
            onRecordingChanged = { recording ->
                RemoteCameraCoordinator.onRecordingStateChanged(recording)
            },
            onPhotoSaved = {
                RemoteCameraCoordinator.notifyPhotoCaptured()
            }
        )
        controller = ctrl
        RemoteCameraCoordinator.attachCameraXController(ctrl)

        setContent {
            OppoCamMobileTheme {
                val state by RemoteCameraCoordinator.state.collectAsState()
                var previewView by remember { mutableStateOf<PreviewView?>(null) }

                LaunchedEffect(previewView, state.lensFacing) {
                    val pv = previewView ?: return@LaunchedEffect
                    ctrl.bind(
                        lifecycleOwner = this@CameraXRemoteActivity,
                        previewView = pv,
                        lensFacing = state.lensFacing,
                        initialZoom = state.zoomRatio
                    )
                }

                LaunchedEffect(state.isLiveViewfinderActive) {
                    ctrl.isStreamingEnabled = state.isLiveViewfinderActive
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                previewView = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Top status pill
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (state.captureMode == CaptureMode.VIDEO) {
                                    Icons.Rounded.FiberManualRecord
                                } else {
                                    Icons.Rounded.PhotoCamera
                                },
                                contentDescription = null,
                                tint = if (state.isRecording) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                            Text(
                                text = "Watch Remote · ${String.format(Locale.US, "%.1fx", state.zoomRatio)}",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    // Bottom minimal controls
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp)
                    ) {
                        FilledTonalIconButton(onClick = { RemoteCameraCoordinator.flipLens() }) {
                            Icon(Icons.Rounded.Cameraswitch, contentDescription = "Flip camera")
                        }
                        FilledTonalIconButton(onClick = { finish() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        RemoteCameraCoordinator.detachCameraXController(controller)
        controller?.release()
        controller = null
        super.onDestroy()
    }
}
