package com.alba.assistant.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.alba.assistant.diag.AlbaLog

/**
 * Phase 13: her hands inside apps — granted by Hassan in
 * Android's own accessibility settings, revocable there.
 *
 * Privacy shape, by design:
 * - She reads a screen only when a tool asks, or keeps ONE
 *   in-memory snapshot of the last other app he was in so
 *   «شنو كاين في الشاشة؟» can answer after he switches to
 *   her. The snapshot is never persisted and never logged.
 * - Acting (tap/scroll) is approval-gated in the task
 *   engine before it ever reaches this service.
 */
class AlbaAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSnapshot: Runnable? = null

    override fun onServiceConnected() {
        instance = this
        AlbaLog.info(TAG, "accessibility service connected")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        pendingSnapshot?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        // Let the new window settle before remembering it.
        pendingSnapshot?.let { handler.removeCallbacks(it) }
        val capture = Runnable { captureSnapshot(pkg) }
        pendingSnapshot = capture
        handler.postDelayed(capture, SNAPSHOT_DELAY_MS)
    }

    private fun captureSnapshot(expectedPackage: String) {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (pkg != expectedPackage || pkg == packageName) return
        val elements = walk(root).map { it.first }
        if (elements.isEmpty()) return
        lastOtherSnapshot = ScreenSummary.Snapshot(
            packageName = pkg,
            appLabel = appLabel(pkg),
            timestampMs = System.currentTimeMillis(),
            elements = elements,
        )
    }

    /** Live read of whatever window is active right now. */
    fun readActiveWindow(): ScreenSummary.Snapshot? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString() ?: return null
        return ScreenSummary.Snapshot(
            packageName = pkg,
            appLabel = appLabel(pkg),
            timestampMs = System.currentTimeMillis(),
            elements = walk(root).map { it.first },
        )
    }

    /**
     * Taps the element answering to [query] in the active
     * window. Returns the matched label, or null when
     * nothing on screen answers to that name.
     */
    fun tapByName(query: String): String? {
        val root = rootInActiveWindow ?: return null
        val nodes = walk(root)
        val target = ScreenSummary.findTapTarget(nodes.map { it.first }, query)
            ?: return null
        val node = nodes.firstOrNull { it.first == target }?.second
        if (node != null && clickNodeOrAncestor(node)) return target.text
        // Custom views that ignore ACTION_CLICK still answer
        // to a real finger at their centre.
        return if (gestureTap(target.centerX, target.centerY)) target.text else null
    }

    /** Scrolls the active window; true when something scrolled. */
    fun scroll(down: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findScrollable(root)
        if (scrollable != null) {
            val action = if (down) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (scrollable.performAction(action)) return true
        }
        val bounds = Rect()
        root.getBoundsInScreen(bounds)
        val x = bounds.centerX().toFloat()
        val fromY = if (down) bounds.bottom * 0.75f else bounds.top + bounds.height() * 0.25f
        val toY = if (down) bounds.top + bounds.height() * 0.25f else bounds.bottom * 0.75f
        val path = Path().apply {
            moveTo(x, fromY)
            lineTo(x, toY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 8) {
            if (current.isClickable &&
                current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return true
            }
            current = current.parent
            hops++
        }
        return false
    }

    private fun gestureTap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findScrollable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node.isScrollable && node.isVisibleToUser) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    /**
     * Extracts the visible named elements of a window with
     * their nodes (nodes are used immediately, never kept).
     */
    private fun walk(
        root: AccessibilityNodeInfo,
    ): List<Pair<ScreenSummary.Element, AccessibilityNodeInfo>> {
        val out = mutableListOf<Pair<ScreenSummary.Element, AccessibilityNodeInfo>>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node.isVisibleToUser) {
                val text = (node.text?.toString()?.trim().orEmpty())
                    .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
                if (text.isNotEmpty()) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    out += ScreenSummary.Element(
                        text = text.take(MAX_TEXT),
                        clickable = node.isClickable,
                        centerX = bounds.centerX(),
                        centerY = bounds.centerY(),
                    ) to node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return out
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        pkg.substringAfterLast('.')
    }

    companion object {
        private const val TAG = "Access"
        private const val MAX_NODES = 400
        private const val MAX_TEXT = 200
        private const val SNAPSHOT_DELAY_MS = 800L

        @Volatile
        var instance: AlbaAccessibilityService? = null
            private set

        /** The last other-app screen, memory only. */
        @Volatile
        var lastOtherSnapshot: ScreenSummary.Snapshot? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val component = ComponentName(
                context,
                AlbaAccessibilityService::class.java,
            ).flattenToString()
            return enabled.split(':').any { it.equals(component, ignoreCase = true) }
        }
    }
}
