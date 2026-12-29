package dev.phonemirror.ui

import android.app.Activity
import android.widget.LinearLayout

/** Private apps need an accessibility service, which only the "privacy" build contains. */
@Suppress("UNUSED_PARAMETER")
class PrivateAppsSection(activity: Activity) {
    fun addTo(root: LinearLayout) {}
    fun refresh() {}
}
