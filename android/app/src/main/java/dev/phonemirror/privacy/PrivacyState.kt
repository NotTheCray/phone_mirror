package dev.phonemirror.privacy

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether a "private app" is on screen. Fed by [PrivacyAccessibilityService] with the packages of
 * all visible app windows and by the app with the user's list of private apps.
 */
class PrivacyState {
    private var privateApps: Set<String> = emptySet()
    private var visible: Set<String> = emptySet()
    private val _isPrivate = MutableStateFlow(false)
    val isPrivate: StateFlow<Boolean> = _isPrivate

    @Synchronized
    fun setPrivateApps(apps: Set<String>) {
        privateApps = apps.toSet()
        recompute()
    }

    /** Packages of the visible app windows. Empty (mid-transition) keeps the last state. */
    @Synchronized
    fun onVisibleApps(packages: Set<String>) {
        if (packages.isEmpty()) return
        visible = packages.toSet()
        recompute()
    }

    private fun recompute() {
        _isPrivate.value = visible.any { it in privateApps }
    }
}

/** Process-wide instance shared by the accessibility service, the UI and the mirror service. */
object Privacy {
    val state = PrivacyState()
}
