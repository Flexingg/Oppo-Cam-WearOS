package com.oppocam.wear.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.oppocam.shared.CameraEngineMode
import com.oppocam.shared.CameraState
import com.oppocam.shared.CaptureMode
import com.oppocam.shared.TimerOption

/**
 * Wear OS Material 3 Expressive Quick Controls sheet opened by swiping up from
 * the viewfinder. Uses TransformingLazyColumn + EdgeButton for native Pixel Watch 5 feel.
 */
@Composable
fun ControlsDrawerSheet(
    cameraState: CameraState,
    onCycleTimer: () -> Unit,
    onToggleCaptureMode: () -> Unit,
    onFlipLens: () -> Unit,
    onToggleEngineMode: () -> Unit,
    onToggleLiveViewfinder: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec: TransformationSpec = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = onDismiss,
                buttonSize = EdgeButtonSize.Small
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Back to viewfinder")
            }
        }
    ) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 12.dp,
                start = 12.dp,
                end = 12.dp
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                ListHeader(
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier.transformedHeight(this, transformationSpec)
                ) {
                    Text("Camera Controls")
                }
            }

            // Timer selector (Off -> 3s -> 10s)
            item {
                Button(
                    onClick = onCycleTimer,
                    label = { Text("Timer") },
                    secondaryLabel = {
                        Text(
                            when (cameraState.timer) {
                                TimerOption.OFF -> "Off"
                                TimerOption.THREE_SEC -> "3 seconds"
                                TimerOption.TEN_SEC -> "10 seconds"
                            }
                        )
                    },
                    icon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                )
            }

            // Photo / Video Toggle
            item {
                Button(
                    onClick = onToggleCaptureMode,
                    label = {
                        Text(if (cameraState.captureMode == CaptureMode.PHOTO) "Mode: Photo" else "Mode: Video")
                    },
                    secondaryLabel = { Text("Or swipe left/right") },
                    icon = {
                        Icon(
                            imageVector = if (cameraState.captureMode == CaptureMode.PHOTO) {
                                Icons.Rounded.PhotoCamera
                            } else {
                                Icons.Rounded.Videocam
                            },
                            contentDescription = null
                        )
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                )
            }

            // Flip Front / Back Lens
            item {
                Button(
                    onClick = onFlipLens,
                    label = { Text("Flip Camera") },
                    secondaryLabel = { Text("Or double-tap preview") },
                    icon = { Icon(Icons.Rounded.Cameraswitch, contentDescription = null) },
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                )
            }

            // Engine Mode: Stock Oppo Hasselblad vs Instant CameraX
            item {
                Button(
                    onClick = onToggleEngineMode,
                    label = {
                        Text(
                            if (cameraState.engineMode == CameraEngineMode.STOCK_OPPO) {
                                "Stock Oppo"
                            } else {
                                "Instant CameraX"
                            }
                        )
                    },
                    secondaryLabel = {
                        Text(
                            if (cameraState.engineMode == CameraEngineMode.STOCK_OPPO) {
                                "Hasselblad · Tap for CameraX"
                            } else {
                                "Zero-popup · Tap for Stock"
                            }
                        )
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                )
            }

            // Live Viewfinder Toggle
            item {
                SwitchButton(
                    checked = cameraState.isLiveViewfinderActive,
                    onCheckedChange = onToggleLiveViewfinder,
                    label = { Text("Live Viewfinder") },
                    icon = { Icon(Icons.Rounded.Visibility, contentDescription = null) },
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                )
            }
        }
    }
}
