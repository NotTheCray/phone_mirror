package dev.phonemirror.privacy

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Reports which apps have a visible window, so the mirror can black out private apps the moment
 * they appear. Reads only package names of app windows – never screen content.
 */
class PrivacyAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        Privacy.state.setPrivateApps(dev.phonemirror.Prefs(this).privateApps)
        report()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = report()

    override fun onInterrupt() {}

    private fun report() {
        val packages = runCatching {
            windows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .mapNotNull { w -> w.root?.let { node -> node.packageName?.toString().also { node.recycleCompat() } } }
                .toSet()
        }.getOrDefault(emptySet())
        Privacy.state.onVisibleApps(packages)
    }

    @Suppress("DEPRECATION")
    private fun android.view.accessibility.AccessibilityNodeInfo.recycleCompat() {
        if (android.os.Build.VERSION.SDK_INT < 33) recycle()
    }

    companion object {
        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, PrivacyAccessibilityService::class.java).flattenToString()
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return enabled.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
