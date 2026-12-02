package com.oppocam.mobile.stock

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.oppocam.shared.CaptureMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * AccessibilityService bridging Pixel Watch commands directly into the
 * stock Oppo Find X9 Pro (ColorOS) Camera app (`com.oplus.camera`).
 *
 * Includes multi-strategy node matching (view IDs, content descriptions, labels)
 * plus a live UI node inspector so any ColorOS update can be verified immediately.
 */
class OppoCameraAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        Log.d(TAG, "OppoCameraAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg in OPPO_CAMERA_PACKAGES) {
            _isStockCameraForeground.value = true
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                refreshNodeSnapshot()
            }
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            _isStockCameraForeground.value = false
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "OppoCameraAccessibilityService interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        _isStockCameraForeground.value = false
    }

    fun refreshNodeSnapshot() {
        val root = rootInActiveWindow ?: return
        val dump = mutableListOf<String>()
        collectNodes(root, dump, 0)
        _inspectedNodes.value = dump.take(60)
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || out.size >= 60) return
        val id = node.viewIdResourceName?.substringAfterLast("/") ?: ""
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val text = node.text?.toString()?.trim().orEmpty()
        if (node.isClickable || id.isNotEmpty() || desc.isNotEmpty() || text.isNotEmpty()) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val label = buildString {
                if (id.isNotEmpty()) append("#$id ")
                if (desc.isNotEmpty()) append("desc=\"$desc\" ")
                if (text.isNotEmpty()) append("text=\"$text\" ")
                append("[${rect.left},${rect.top}-${rect.right},${rect.bottom}]")
                if (node.isClickable) append(" (clickable)")
            }
            out.add(label.trim())
        }
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), out, depth + 1)
        }
    }

    fun clickShutter(): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = findNodeByHints(
            root = root,
            idSubstrings = listOf("shutter_button", "camera_shutter", "capture_button", "btn_shutter"),
            descOrTextSubstrings = listOf("shutter", "take photo", "take picture", "start recording", "stop recording", "capture")
        )
        return node?.performClickOrParent() ?: false
    }

    fun clickFlipCamera(): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = findNodeByHints(
            root = root,
            idSubstrings = listOf("switch_camera", "camera_switcher", "front_back", "switch_button"),
            descOrTextSubstrings = listOf("switch camera", "front camera", "rear camera", "back camera", "flip")
        )
        return node?.performClickOrParent() ?: false
    }

    fun selectCaptureMode(mode: CaptureMode): Boolean {
        val root = rootInActiveWindow ?: return false
        val hints = when (mode) {
            CaptureMode.PHOTO -> listOf("photo", "camera")
            CaptureMode.VIDEO -> listOf("video")
        }
        val node = findNodeByExactOrContainsText(root, hints)
        return node?.performClickOrParent() ?: false
    }

    /**
     * Attempts to click the closest ColorOS zoom pill (0.6x, 1x, 2x, 3x, 6x, etc.)
     * and falls back to a pinch-zoom gesture on the viewfinder if needed.
     */
    fun setZoomTarget(targetZoom: Float, previousZoom: Float): Boolean {
        val root = rootInActiveWindow ?: return false
        val presetCandidates = listOf(0.6f, 1.0f, 2.0f, 3.0f, 6.0f, 10.0f)
        val nearest = presetCandidates.minByOrNull { abs(it - targetZoom) }
        if (nearest != null && abs(nearest - targetZoom) <= 0.35f) {
            val formatted = if (nearest == nearest.toInt().toFloat()) {
                "${nearest.toInt()}x"
            } else {
                "${nearest}x"
            }
            val altFormatted = formatted.removeSuffix("x")
            val node = findNodeByExactOrContainsText(root, listOf(formatted, altFormatted))
            if (node != null && node.performClickOrParent()) {
                return true
            }
        }
        // Fallback: dispatch a gentle pinch-in or pinch-out gesture in the viewfinder center
        return dispatchPinchZoom(zoomIn = targetZoom > previousZoom)
    }

    private fun dispatchPinchZoom(zoomIn: Boolean): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels * 0.42f
        val innerOffset = dm.widthPixels * 0.08f
        val outerOffset = dm.widthPixels * 0.24f

        val startOffset = if (zoomIn) innerOffset else outerOffset
        val endOffset = if (zoomIn) outerOffset else innerOffset

        val path1 = Path().apply {
            moveTo(cx - startOffset, cy)
            lineTo(cx - endOffset, cy)
        }
        val path2 = Path().apply {
            moveTo(cx + startOffset, cy)
            lineTo(cx + endOffset, cy)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0, 180))
            .addStroke(GestureDescription.StrokeDescription(path2, 0, 180))
            .build()

        return dispatchGesture(gesture, null, null)
    }

    private fun findNodeByHints(
        root: AccessibilityNodeInfo,
        idSubstrings: List<String>,
        descOrTextSubstrings: List<String>
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var secondaryMatch: AccessibilityNodeInfo? = null

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val id = current.viewIdResourceName?.lowercase().orEmpty()
            val desc = current.contentDescription?.toString()?.lowercase().orEmpty()
            val text = current.text?.toString()?.lowercase().orEmpty()

            if (idSubstrings.any { id.contains(it) }) {
                return current
            }
            if (secondaryMatch == null && descOrTextSubstrings.any { desc.contains(it) || text.contains(it) }) {
                secondaryMatch = current
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return secondaryMatch
    }

    private fun findNodeByExactOrContainsText(
        root: AccessibilityNodeInfo,
        targets: List<String>
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var partial: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val text = current.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = current.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (targets.any { text == it || desc == it }) {
                return current
            }
            if (partial == null && targets.any { text.contains(it) || desc.contains(it) }) {
                partial = current
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return partial
    }

    private fun AccessibilityNodeInfo.performClickOrParent(): Boolean {
        var cur: AccessibilityNodeInfo? = this
        repeat(4) {
            if (cur == null) return false
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur.parent
        }
        return false
    }

    companion object {
        private const val TAG = "OppoCamA11y"
        private val OPPO_CAMERA_PACKAGES = setOf(
            "com.oplus.camera",
            "com.oppo.camera",
            "com.oneplus.camera"
        )

        @Volatile
        var instance: OppoCameraAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _isStockCameraForeground = MutableStateFlow(false)
        val isStockCameraForeground: StateFlow<Boolean> = _isStockCameraForeground.asStateFlow()

        private val _inspectedNodes = MutableStateFlow<List<String>>(emptyList())
        val inspectedNodes: StateFlow<List<String>> = _inspectedNodes.asStateFlow()
    }
}
