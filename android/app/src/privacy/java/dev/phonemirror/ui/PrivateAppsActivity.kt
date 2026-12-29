package dev.phonemirror.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.phonemirror.Prefs
import dev.phonemirror.privacy.Privacy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pick the apps that are shown black on the PC while they are open. */
class PrivateAppsActivity : Activity() {
    private data class App(val pkg: String, val label: String, val icon: Drawable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private var apps: List<App> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(8))
            setBackgroundColor(Color.rgb(18, 18, 18))
        }
        root.addView(TextView(this).apply {
            text = "Private Apps"; textSize = 24f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = "Ist eine dieser Apps offen, sieht man am PC nur „🔒 Private App“ – kein Bild, kein Ton. " +
                "Diese Funktion ist noch experimentell."
            textSize = 13f; setTextColor(Color.rgb(170, 170, 170)); setPadding(0, dp(6), 0, dp(10))
        })
        val search = EditText(this).apply {
            hint = "Suchen …"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); isSingleLine = true
        }
        root.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = render(s?.toString().orEmpty())
        })
        scope.launch {
            apps = withContext(Dispatchers.IO) { loadApps() }
            render(search.text.toString())
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun loadApps(): List<App> {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != packageName }
            .map { App(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
            .sortedBy { it.label.lowercase() }
    }

    private fun render(filter: String) {
        val chosen = prefs.privateApps
        list.removeAllViews()
        // chosen apps first, then the rest
        val shown = apps.filter { filter.isBlank() || it.label.contains(filter, ignoreCase = true) }
            .sortedBy { it.pkg !in chosen }
        for (app in shown) {
            list.addView(CheckBox(this).apply {
                text = app.label; textSize = 16f; setTextColor(Color.WHITE)
                isChecked = app.pkg in chosen
                compoundDrawablePadding = dp(12)
                val icon = app.icon.mutate().apply { setBounds(0, 0, dp(36), dp(36)) }
                setCompoundDrawablesRelative(null, null, icon, null)
                setPadding(dp(8), dp(10), 0, dp(10))
                setOnCheckedChangeListener { _, on ->
                    val next = prefs.privateApps.let { if (on) it + app.pkg else it - app.pkg }
                    prefs.privateApps = next
                    Privacy.state.setPrivateApps(next)
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
