package dev.phonemirror.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.phonemirror.Prefs
import dev.phonemirror.R
import dev.phonemirror.privacy.PrivacyAccessibilityService

/** Main screen part for the private apps: picker, state and shortcut to the accessibility settings. */
class PrivateAppsSection(private val activity: Activity) {
    private val prefs = Prefs(activity)
    private val title = text("Private Apps (experimentell)").apply { typeface = Typeface.DEFAULT_BOLD }
    private val pickButton = Button(activity).apply {
        setOnClickListener { activity.startActivity(Intent(activity, PrivateAppsActivity::class.java)) }
    }
    private val status = text("")
    private val accessibilityButton = Button(activity).apply {
        text = "Bedienungshilfe einschalten"
        setOnClickListener { openAccessibilitySettings() }
    }

    fun addTo(root: LinearLayout) {
        root.addView(title)
        root.addView(pickButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(status)
        root.addView(accessibilityButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun refresh() {
        val count = prefs.privateApps.size
        pickButton.text = if (count == 0) "Private Apps auswählen" else "Private Apps ($count)"
        val on = PrivacyAccessibilityService.isEnabled(activity)
        accessibilityButton.visibility = if (on) View.GONE else View.VISIBLE
        status.text = when {
            on -> "Private Apps werden am PC automatisch schwarz. Verlass dich noch nicht blind darauf."
            count > 0 -> "Bedienungshilfe ist aus – private Apps sind am PC gerade NICHT geschützt."
            else -> "Für Private Apps einmalig die Bedienungshilfe „Phone Mirror – Private Apps“ einschalten."
        }
        val color = if (!on && count > 0) Color.rgb(255, 170, 80) else Color.rgb(170, 170, 170)
        status.setTextColor(color)
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(if (on) R.drawable.ic_check else if (count > 0) R.drawable.ic_alert else 0, 0, 0, 0)
        status.compoundDrawableTintList = ColorStateList.valueOf(color)
        status.compoundDrawablePadding = dp(8)
    }

    private fun openAccessibilitySettings() {
        val component = ComponentName(activity, PrivacyAccessibilityService::class.java)
        val direct = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, component.flattenToString())
        runCatching { activity.startActivity(direct) }
            .onFailure { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    private fun text(value: String) = TextView(activity).apply {
        text = value; textSize = 13f; setTextColor(Color.rgb(235, 235, 235))
        setPadding(0, dp(10), 0, dp(4))
    }

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
}
