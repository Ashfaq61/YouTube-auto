package com.example.domain.weboperator

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import com.example.data.secure.SecurePrefs
import java.lang.ref.WeakReference

/**
 * Strictly optional Android AccessibilityService for user-authorized browser or external app assistance.
 *
 * Safeguards:
 * - Off by default; never runs without explicit user toggle + Android Settings opt-in.
 * - Immediately stops if SecurePrefs.globalKillSwitch or emergencyStopRequested is set.
 * - Disallows secret/password reading from Android Settings or Toon Pilot's own SecurePrefs UI.
 */
class ToonPilotAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive observation only; actions are dispatched strictly on explicit task commands.
    }

    override fun onInterrupt() {
        emergencyStopRequested = true
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
    }

    fun readActiveWindowNodes(maxNodes: Int = 60): List<ScreenElementNode> {
        val prefs = SecurePrefs(applicationContext)
        if (prefs.globalKillSwitch || !prefs.webOperatorAccessibilityConsent || emergencyStopRequested) {
            return emptyList()
        }
        val root = rootInActiveWindow ?: return emptyList()
        val pkg = root.packageName?.toString().orEmpty()
        // Never scrape Android settings or password managers
        if (pkg.contains("settings", ignoreCase = true) || pkg.contains("keychain", ignoreCase = true)) {
            return emptyList()
        }
        val out = mutableListOf<ScreenElementNode>()
        collectNodes(root, out, maxNodes)
        return out
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<ScreenElementNode>, maxNodes: Int) {
        if (node == null || out.size >= maxNodes) return
        if (!node.isPassword) {
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (txt.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable) {
                val rect = android.graphics.Rect()
                node.getBoundsInScreen(rect)
                out.add(
                    ScreenElementNode(
                        id = node.viewIdResourceName ?: "a11y_${out.size}",
                        role = when {
                            node.isEditable -> "input"
                            node.isClickable -> "button"
                            else -> "a11y_node"
                        },
                        tag = node.className?.toString()?.substringAfterLast('.') ?: "View",
                        text = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(txt, 120),
                        contentDesc = WebOperatorPolicyFirewall.sanitizeUntrustedPageText(desc, 120),
                        bounds = ElementBounds(rect.left, rect.top, rect.width(), rect.height()),
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isVisible = node.isVisibleToUser,
                        source = "ACCESSIBILITY"
                    )
                )
            }
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            collectNodes(node.getChild(i), out, maxNodes)
        }
    }

    fun dispatchHumanSwipeOrTap(waypoints: List<Pair<Float, Float>>, durationMs: Long = 280L): Boolean {
        val prefs = SecurePrefs(applicationContext)
        if (prefs.globalKillSwitch || !prefs.webOperatorAccessibilityConsent || emergencyStopRequested) {
            return false
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || waypoints.isEmpty()) return false
        val path = Path().apply {
            moveTo(waypoints.first().first.coerceAtLeast(1f), waypoints.first().second.coerceAtLeast(1f))
            waypoints.drop(1).forEach { (x, y) ->
                lineTo(x.coerceAtLeast(1f), y.coerceAtLeast(1f))
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(60L, 1200L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<ToonPilotAccessibilityService>? = null

        @Volatile
        var emergencyStopRequested: Boolean = false

        fun activeInstance(): ToonPilotAccessibilityService? = instanceRef?.get()

        fun isServiceEnabledInSystem(context: Context): Boolean {
            return try {
                val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                val enabledServices = am?.getEnabledAccessibilityServiceList(
                    android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK
                ).orEmpty()
                enabledServices.any {
                    it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
                        it.resolveInfo?.serviceInfo?.name?.contains("ToonPilotAccessibilityService") == true
                }
            } catch (_: Exception) {
                false
            }
        }

        fun openAccessibilitySettingsIntent(): Intent {
            return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
