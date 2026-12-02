package com.oppocam.mobile

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.oppocam.mobile.shizuku.ShizukuHelper
import com.oppocam.mobile.stock.MediaProjectionStreamService
import com.oppocam.mobile.stock.OppoCameraAccessibilityService
import com.oppocam.mobile.theme.OppoCamMobileTheme
import com.oppocam.mobile.wear.RemoteCameraCoordinator
import com.oppocam.mobile.wear.WearSyncManager
import com.oppocam.shared.CameraEngineMode
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RemoteCameraCoordinator.init(this)

        setContent {
            OppoCamMobileTheme {
                CompanionHomeScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        RemoteCameraCoordinator.refreshCapabilities()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompanionHomeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val cameraState by RemoteCameraCoordinator.state.collectAsState()
    val watchName by WearSyncManager.connectedWatchName.collectAsState()
    val shizukuAvailable by ShizukuHelper.isAvailable.collectAsState()
    val shizukuPerm by ShizukuHelper.hasPermission.collectAsState()
    val shizukuBound by ShizukuHelper.serviceBound.collectAsState()
    val a11yConnected by OppoCameraAccessibilityService.isConnected.collectAsState()
    val projectionStreaming by MediaProjectionStreamService.isStreaming.collectAsState()
    val inspectedNodes by OppoCameraAccessibilityService.inspectedNodes.collectAsState()

    var showInspector by remember { mutableStateOf(false) }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                add(Manifest.permission.READ_MEDIA_IMAGES)
            }
        }.toTypedArray()
    }

    var hasRuntimePermissions by remember {
        mutableStateOf(
            requiredPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasRuntimePermissions = results.values.all { it }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            MediaProjectionStreamService.start(context, result.resultCode, data)
            RemoteCameraCoordinator.launchCurrentCamera()
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "OppoCam Wear",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = watchName?.let { "Connected to $it" } ?: "Waiting for Pixel Watch",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Status Card
            item {
                Card(
                    shape = RoundedCornerShape(32.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Watch,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = if (watchName != null) "Pixel Watch Linked" else "No Watch Detected",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = cameraState.statusMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }

                        // Engine Mode Switcher
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = cameraState.engineMode == CameraEngineMode.STOCK_OPPO,
                                onClick = { RemoteCameraCoordinator.setEngineMode(CameraEngineMode.STOCK_OPPO) },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                            ) {
                                Text("Stock Oppo")
                            }
                            SegmentedButton(
                                selected = cameraState.engineMode == CameraEngineMode.CAMERAX,
                                onClick = { RemoteCameraCoordinator.setEngineMode(CameraEngineMode.CAMERAX) },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                            ) {
                                Text("Instant CameraX")
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { RemoteCameraCoordinator.launchCurrentCamera() },
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 14.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Launch")
                            }

                            if (cameraState.engineMode == CameraEngineMode.STOCK_OPPO) {
                                FilledTonalButton(
                                    onClick = {
                                        if (projectionStreaming) {
                                            MediaProjectionStreamService.stop(context)
                                        } else {
                                            scope.launch {
                                                if (shizukuBound) {
                                                    ShizukuHelper.grantProjectMediaAppOp(context.packageName)
                                                }
                                                val mgr = context.getSystemService(MediaProjectionManager::class.java)
                                                mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(20.dp),
                                    colors = if (projectionStreaming) {
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    } else {
                                        ButtonDefaults.filledTonalButtonColors()
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 14.dp)
                                ) {
                                    Icon(
                                        imageVector = if (projectionStreaming) Icons.Rounded.Stop else Icons.Rounded.ScreenShare,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (projectionStreaming) "Stop Stream" else "12 FPS Cast")
                                }
                            }
                        }
                    }
                }
            }

            // Setup Checklist Header
            item {
                Text(
                    text = "Find X9 Pro Setup",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // 1. Shizuku Privilege Card
            item {
                SetupActionCard(
                    icon = Icons.Rounded.Bolt,
                    title = "Shizuku Privileged Bridge",
                    subtitle = when {
                        shizukuBound -> "Active · Zero-popup Stock viewfinder & volume shutter ready"
                        shizukuPerm -> "Authorized · Connecting service…"
                        shizukuAvailable -> "Shizuku detected · Tap to authorize"
                        else -> "Start Shizuku app for zero-popup Stock viewfinder & background launch"
                    },
                    isReady = shizukuBound,
                    actionLabel = if (shizukuAvailable) "Authorize" else "Refresh",
                    onAction = {
                        if (shizukuAvailable) ShizukuHelper.requestPermission()
                        else ShizukuHelper.refreshState()
                    }
                )
            }

            // 2. Accessibility Service Card
            item {
                SetupActionCard(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "Stock Oppo Camera Controls",
                    subtitle = if (a11yConnected) {
                        "Active · Shutter, Photo/Video, Zoom & Flip bridged to com.oplus.camera"
                    } else {
                        "Enable 'OppoCam Stock Camera Bridge' in Accessibility Settings"
                    },
                    isReady = a11yConnected,
                    actionLabel = "Open Settings",
                    onAction = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                )
            }

            // 3. Camera / Audio / Media Permissions Card
            item {
                SetupActionCard(
                    icon = Icons.Rounded.CameraAlt,
                    title = "Camera, Mic & Photo Review",
                    subtitle = if (hasRuntimePermissions) {
                        "Granted · Instant CameraX & post-shot watch previews ready"
                    } else {
                        "Needed for Instant CameraX mode and sending post-shot thumbnails"
                    },
                    isReady = hasRuntimePermissions,
                    actionLabel = "Grant",
                    onAction = { permissionLauncher.launch(requiredPermissions) }
                )
            }

            // 4. ColorOS Background Battery Tip
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ColorOS Background Activity",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Set Battery Usage → Allow background activity so your watch wakes the phone reliably.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(intent)
                        }) {
                            Text("App Info")
                        }
                    }
                }
            }

            // 5. Stock Camera Node Inspector (for verifying Find X9 Pro IDs)
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "ColorOS Camera UI Inspector",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${inspectedNodes.size} nodes captured from last Oppo Camera view",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { showInspector = !showInspector }) {
                                Icon(
                                    imageVector = if (showInspector) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null
                                )
                            }
                        }
                        AnimatedVisibility(visible = showInspector) {
                            Column(
                                modifier = Modifier.padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (inspectedNodes.isEmpty()) {
                                    Text(
                                        text = "Open the stock Oppo Camera app once with Accessibility enabled to inspect button IDs.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    inspectedNodes.take(20).forEach { line ->
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SetupActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isReady: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isReady) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isReady) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (isReady) {
                        MaterialTheme.colorScheme.onSecondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(10.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!isReady) {
                FilledTonalButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
