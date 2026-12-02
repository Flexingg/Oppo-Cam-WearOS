package com.oppocam.mobile.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.IBinder
import android.util.Log
import com.oppocam.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream

/**
 * Manages Shizuku binder lifecycle, permission requests, and privileged actions
 * for controlling the stock Oppo Find X9 Pro camera seamlessly.
 */
object ShizukuHelper {
    private const val TAG = "ShizukuHelper"
    const val REQUEST_CODE_SHIZUKU = 4091

    private val _isAvailable = MutableStateFlow(false)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val _hasPermission = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val _serviceBound = MutableStateFlow(false)
    val serviceBound: StateFlow<Boolean> = _serviceBound.asStateFlow()

    @Volatile
    private var shellService: IShizukuShellService? = null

    private var initialized = false
    private var appContext: Context? = null

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shellService = IShizukuShellService.Stub.asInterface(service)
            _serviceBound.value = shellService != null
            Log.d(TAG, "ShizukuShellService bound: ${_serviceBound.value}")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            _serviceBound.value = false
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshState()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        _isAvailable.value = false
        _hasPermission.value = false
        _serviceBound.value = false
        shellService = null
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                _hasPermission.value = grantResult == PackageManager.PERMISSION_GRANTED
                if (_hasPermission.value) {
                    bindShellService()
                }
            }
        }

    fun init(context: Context) {
        if (initialized) {
            refreshState()
            return
        }
        appContext = context.applicationContext
        initialized = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        refreshState()
    }

    fun refreshState() {
        val pingOk = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        _isAvailable.value = pingOk
        if (!pingOk) {
            _hasPermission.value = false
            _serviceBound.value = false
            return
        }
        val granted = runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        _hasPermission.value = granted
        if (granted && shellService == null) {
            bindShellService()
        }
    }

    fun requestPermission() {
        if (!_isAvailable.value) return
        runCatching {
            if (!Shizuku.isPreV11() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            } else {
                _hasPermission.value = true
                bindShellService()
            }
        }
    }

    private fun bindShellService() {
        val ctx = appContext ?: return
        val args = Shizuku.UserServiceArgs(
            ComponentName(ctx.packageName, ShizukuShellService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        runCatching {
            Shizuku.bindUserService(args, userServiceConnection)
        }.onFailure {
            Log.e(TAG, "Failed to bind Shizuku UserService", it)
        }
    }

    suspend fun exec(command: String): String? = withContext(Dispatchers.IO) {
        val svc = shellService ?: return@withContext null
        runCatching { svc.exec(command) }.getOrNull()
    }

    /**
     * Grants PROJECT_MEDIA appop so MediaProjection can be approved cleanly.
     */
    suspend fun grantProjectMediaAppOp(packageName: String) {
        exec("appops set $packageName PROJECT_MEDIA allow")
    }

    /**
     * Reliably launches the stock Oppo Camera app (even from background).
     */
    suspend fun launchStockOppoCamera(): Boolean {
        val result = exec(
            "am start -a android.media.action.STILL_IMAGE_CAMERA " +
                "--activity-brought-to-front --activity-reorder-to-front"
        )
        return result != null && !result.startsWith("ERROR:")
    }

    /**
     * Triggers the stock Oppo Camera shutter via Volume Down keyevent.
     * Works regardless of ColorOS UI layout changes.
     */
    suspend fun triggerVolumeShutter(): Boolean {
        val result = exec("input keyevent 25")
        return result != null && !result.startsWith("ERROR:")
    }

    /**
     * Captures a single cropped, downscaled JPEG viewfinder frame using Shizuku's
     * privileged `screencap -p` (zero MediaProjection consent dialogs!).
     */
    suspend fun captureViewfinderJpeg(
        targetSizePx: Int = 320,
        jpegQuality: Int = 55
    ): ByteArray? = withContext(Dispatchers.IO) {
        val svc = shellService ?: return@withContext null
        val pngBytes = runCatching { svc.captureScreenPng() }.getOrNull()
        if (pngBytes == null || pngBytes.isEmpty()) return@withContext null

        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
        val full = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size, opts) ?: return@withContext null
        try {
            // Crop to center-upper square where the Oppo Camera viewfinder sits
            val side = minOf(full.width, full.height)
            val left = (full.width - side) / 2
            val top = ((full.height - side) * 0.35f).toInt().coerceIn(0, (full.height - side).coerceAtLeast(0))
            val cropped = Bitmap.createBitmap(full, left, top, side, side)
            val scaled = Bitmap.createScaledBitmap(cropped, targetSizePx, targetSizePx, true)
            if (cropped !== full) cropped.recycle()
            try {
                val out = ByteArrayOutputStream(16 * 1024)
                scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                out.toByteArray()
            } finally {
                scaled.recycle()
            }
        } finally {
            full.recycle()
        }
    }
}
