package com.oppocam.wear.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.oppocam.shared.CameraEngineMode
import com.oppocam.shared.CameraState
import com.oppocam.shared.CaptureMode
import com.oppocam.shared.TimerOption
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/**
 * Full-bleed circular live viewfinder for Pixel Watch 5.
 *
 * Minimalist gesture & crown UX:
 * - Rotate Crown: Smooth zoom (0.6x–10x) with haptics & auto-fading M3E zoom pill
 * - Double-tap viewfinder: Flip front/back camera
 * - Swipe left / right: Toggle Photo <-> Video
 * - Swipe up: Open Material 3 Expressive Quick Controls drawer
 * - Single tap: Show/hide subtle HUD pills
 */
@Composable
fun ViewfinderScreen(
    cameraState: CameraState,
    viewfinderFrame: ImageBitmap?,
    lastPhoto: ImageBitmap?,
    onShutterClick: () -> Unit,
    onFlipLens: () -> Unit,
    onToggleCaptureMode: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onOpenControls: () -> Unit,
    onOpenLastPhoto: () -> Unit,
    onLaunchCamera: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }

    var showMinimalHud by remember { mutableStateOf(true) }
    var transientBadge by remember { mutableStateOf<String?>(null) }
    var badgeCounter by remember { mutableStateOf(0) }
    var localZoom by remember { mutableFloatStateOf(cameraState.zoomRatio) }

    LaunchedEffect(cameraState.zoomRatio) {
        localZoom = cameraState.zoomRatio
    }

    // Request focus so the Pixel Watch 5 rotating crown immediately drives zoom
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // Auto-fade transient zoom / gesture feedback pill
    LaunchedEffect(badgeCounter) {
        if (transientBadge != null) {
            delay(1600L)
            transientBadge = null
        }
    }

    // Haptic pulse on each countdown second
    LaunchedEffect(cameraState.countdownSeconds) {
        if (cameraState.countdownSeconds > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    fun flashBadge(text: String) {
        transientBadge = text
        badgeCounter++
    }

    var horizontalAccum by remember { mutableFloatStateOf(0f) }
    var verticalAccum by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onRotaryScrollEvent { event ->
                val step = if (event.verticalScrollPixels > 0f) 0.25f else -0.25f
                val next = (localZoom + step).coerceIn(cameraState.minZoom, cameraState.maxZoom)
                val rounded = (next * 10f).toInt() / 10f
                if (abs(rounded - localZoom) >= 0.1f) {
                    localZoom = rounded
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onZoomChange(rounded)
                    flashBadge(String.format(Locale.US, "%.1fx", rounded))
                }
                true
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { showMinimalHud = !showMinimalHud },
                    onDoubleTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onFlipLens()
                        flashBadge("Flipping lens")
                    }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { horizontalAccum = 0f },
                    onHorizontalDrag = { _, dragAmount -> horizontalAccum += dragAmount },
                    onDragEnd = {
                        if (abs(horizontalAccum) > 48f) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleCaptureMode()
                            val nextLabel = if (cameraState.captureMode == CaptureMode.PHOTO) "Video" else "Photo"
                            flashBadge(nextLabel)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { verticalAccum = 0f },
                    onVerticalDrag = { _, dragAmount -> verticalAccum += dragAmount },
                    onDragEnd = {
                        if (verticalAccum < -48f) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenControls()
                        }
                    }
                )
            }
    ) {
        // 1. Full-bleed Live Viewfinder (fills the entire circular display)
        if (viewfinderFrame != null) {
            Image(
                bitmap = viewfinderFrame,
                contentDescription = "Live camera viewfinder",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Clean dark expressive waiting state when live preview isn't streaming yet
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = if (cameraState.captureMode == CaptureMode.VIDEO) {
                        Icons.Rounded.Videocam
                    } else {
                        Icons.Rounded.PhotoCamera
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    modifier = Modifier.size(34.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (cameraState.engineMode == CameraEngineMode.STOCK_OPPO) {
                        "Oppo Hasselblad"
                    } else {
                        "CameraX Ready"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = cameraState.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
        }

        // Subtle bottom radial scrim solely behind the shutter so viewfinder stays bright
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.25f),
                        0.22f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.62f)
                    )
                )
        )

        // 2. Top Minimal Expressive Status Pill (Mode / Timer / Transient Zoom)
        val topPillText = transientBadge ?: buildString {
            append(if (cameraState.captureMode == CaptureMode.VIDEO) "VIDEO" else "PHOTO")
            if (cameraState.isRecording) append(" · REC")
            else if (cameraState.timer != TimerOption.OFF) append(" · ${cameraState.timer.label}")
        }

        AnimatedVisibility(
            visible = showMinimalHud || transientBadge != null || cameraState.isRecording,
            enter = fadeIn() + scaleIn(initialScale = 0.88f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (cameraState.isRecording) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f)
                        }
                    )
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleCaptureMode()
                    }
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                if (cameraState.timer != TimerOption.OFF && transientBadge == null && !cameraState.isRecording) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                }
                Text(
                    text = topPillText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (cameraState.isRecording) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }

        // 3. Bottom Minimal Expressive Controls Row: [Last Photo]  [Morphing Shutter]  [Drawer]
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        ) {
            // Left: Last photo thumbnail or quick Flip button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
                    .border(
                        width = 1.5.dp,
                        color = Color.White.copy(alpha = 0.45f),
                        shape = CircleShape
                    )
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (lastPhoto != null) onOpenLastPhoto() else onFlipLens()
                    }
            ) {
                if (lastPhoto != null) {
                    Image(
                        bitmap = lastPhoto,
                        contentDescription = "Last photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = "Flip camera",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Center: Material 3 Expressive Morphing Shutter Button
            ExpressiveShutterButton(
                captureMode = cameraState.captureMode,
                isRecording = cameraState.isRecording,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (!cameraState.isCameraOpen && viewfinderFrame == null) {
                        onLaunchCamera()
                    }
                    onShutterClick()
                }
            )

            // Right: Quick Controls Drawer pill
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenControls()
                    }
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Controls",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 4. Full-screen Material 3 Expressive Countdown Ring Overlay (when 3s/10s timer is active)
        AnimatedVisibility(
            visible = cameraState.countdownSeconds > 0,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 1.1f),
            modifier = Modifier.fillMaxSize()
        ) {
            CountdownOverlay(
                secondsRemaining = cameraState.countdownSeconds,
                totalSeconds = cameraState.timer.seconds.coerceAtLeast(1)
            )
        }
    }
}

@Composable
private fun ExpressiveShutterButton(
    captureMode: CaptureMode,
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val outerScale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "shutterScale"
    )

    val innerCorner by animateDpAsState(
        targetValue = when {
            isRecording -> 10.dp
            isPressed -> 14.dp
            else -> 26.dp
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "innerCorner"
    )

    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 24.dp else 40.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "innerSize"
    )

    val innerColor by animateColorAsState(
        targetValue = when {
            isRecording -> Color(0xFFFF3B30)
            captureMode == CaptureMode.VIDEO -> Color(0xFFFF453A)
            else -> Color.White
        },
        label = "innerColor"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .scale(outerScale)
            .size(54.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .border(width = 3.dp, color = Color.White, shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor)
        )
    }
}

@Composable
private fun CountdownOverlay(
    secondsRemaining: Int,
    totalSeconds: Int
) {
    val progress by animateFloatAsState(
        targetValue = secondsRemaining.toFloat() / totalSeconds.toFloat(),
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "countdownSweep"
    )
    val ringColor = MaterialTheme.colorScheme.primary

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            drawArc(
                color = ringColor.copy(alpha = 0.25f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        Text(
            text = secondsRemaining.toString(),
            fontSize = 64.sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )
    }
}
