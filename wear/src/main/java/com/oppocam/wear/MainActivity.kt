package com.oppocam.wear

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.wear.compose.material3.AppScaffold
import com.oppocam.shared.CameraEngineMode
import com.oppocam.wear.data.PhoneCameraClient
import com.oppocam.wear.theme.OppoCamWearTheme
import com.oppocam.wear.ui.ControlsDrawerSheet
import com.oppocam.wear.ui.DisconnectedScreen
import com.oppocam.wear.ui.PhotoPreviewOverlay
import com.oppocam.wear.ui.ViewfinderScreen

private enum class WearScreenState {
    VIEWFINDER,
    CONTROLS,
    PHOTO_PREVIEW
}

class MainActivity : ComponentActivity() {

    private lateinit var phoneClient: PhoneCameraClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        phoneClient = PhoneCameraClient(this)

        setContent {
            OppoCamWearTheme {
                val phoneNodeId by phoneClient.phoneNodeId.collectAsState()
                val cameraState by phoneClient.cameraState.collectAsState()
                val viewfinderFrame by phoneClient.viewfinderFrame.collectAsState()
                val lastPhoto by phoneClient.lastPhoto.collectAsState()

                var screenState by remember { mutableStateOf(WearScreenState.VIEWFINDER) }

                AppScaffold(timeText = {}) {
                    if (phoneNodeId == null) {
                        DisconnectedScreen(onRetry = { phoneClient.connectAndLaunch() })
                    } else {
                        AnimatedContent(
                            targetState = screenState,
                            transitionSpec = {
                                when (targetState) {
                                    WearScreenState.CONTROLS -> {
                                        (slideInVertically { it / 2 } + fadeIn()) togetherWith fadeOut()
                                    }
                                    WearScreenState.VIEWFINDER -> {
                                        fadeIn() togetherWith (slideOutVertically { it / 2 } + fadeOut())
                                    }
                                    WearScreenState.PHOTO_PREVIEW -> {
                                        fadeIn() togetherWith fadeOut()
                                    }
                                }
                            },
                            label = "wearScreenTransition"
                        ) { target ->
                            when (target) {
                                WearScreenState.VIEWFINDER -> {
                                    ViewfinderScreen(
                                        cameraState = cameraState,
                                        viewfinderFrame = viewfinderFrame,
                                        lastPhoto = lastPhoto,
                                        onShutterClick = { phoneClient.triggerShutter() },
                                        onFlipLens = { phoneClient.flipLens() },
                                        onToggleCaptureMode = { phoneClient.toggleCaptureMode() },
                                        onZoomChange = { phoneClient.setZoom(it) },
                                        onOpenControls = { screenState = WearScreenState.CONTROLS },
                                        onOpenLastPhoto = {
                                            if (lastPhoto != null) {
                                                screenState = WearScreenState.PHOTO_PREVIEW
                                            }
                                        },
                                        onLaunchCamera = { phoneClient.launchCamera() }
                                    )
                                }

                                WearScreenState.CONTROLS -> {
                                    ControlsDrawerSheet(
                                        cameraState = cameraState,
                                        onCycleTimer = { phoneClient.cycleTimer() },
                                        onToggleCaptureMode = { phoneClient.toggleCaptureMode() },
                                        onFlipLens = { phoneClient.flipLens() },
                                        onToggleEngineMode = {
                                            val next = if (cameraState.engineMode == CameraEngineMode.STOCK_OPPO) {
                                                CameraEngineMode.CAMERAX
                                            } else {
                                                CameraEngineMode.STOCK_OPPO
                                            }
                                            phoneClient.setEngineMode(next)
                                        },
                                        onToggleLiveViewfinder = { enabled ->
                                            phoneClient.setLiveViewfinder(enabled)
                                        },
                                        onDismiss = { screenState = WearScreenState.VIEWFINDER }
                                    )
                                }

                                WearScreenState.PHOTO_PREVIEW -> {
                                    val photo = lastPhoto
                                    if (photo != null) {
                                        PhotoPreviewOverlay(
                                            photo = photo,
                                            onDismiss = { screenState = WearScreenState.VIEWFINDER }
                                        )
                                    } else {
                                        screenState = WearScreenState.VIEWFINDER
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        phoneClient.start()
    }

    override fun onStop() {
        phoneClient.stop()
        super.onStop()
    }
}
