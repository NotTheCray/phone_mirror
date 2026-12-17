package dev.phonemirror.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.AdapterView
import android.view.View
import android.content.Intent
import dev.phonemirror.Prefs
import dev.phonemirror.privacy.PrivacyAccessibilityService
import dev.phonemirror.net.PcFinder
import dev.phonemirror.net.PcInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Start/stop, PC picker, audio mode, quality, hints. All user-facing text is German. */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: Prefs
    private lateinit var finder: PcFinder
    private lateinit var status: TextView
    private lateinit var pcGroup: RadioGroup
    private lateinit var startButton: Button
    private lateinit var privateAppsButton: Button
    private lateinit var accessibilityButton: Button
    private lateinit var privacyStatus: TextView
    private var pcs: List<PcInfo> = emptyList()
    private var watchJob: Job? = null

    val presetKeys = listOf("sharp", "smooth", "fast", "saver")
    val presetLabels = listOf("Scharf", "Flüssig", "Schnell", "Sparsam")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        finder = PcFinder(this)
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(android.Manifest.permission.POST_NOTIFICATIONS)
            add(android.Manifest.permission.RECORD_AUDIO)
        }.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
        setContentView(buildUi())
        Controller.state.let { flow -> scope.launch { flow.collect { render(it) } } }
    }

    override fun onResume() {
        super.onResume()
        renderPrivacy()
    }

    private fun renderPrivacy() {
        val count = prefs.privateApps.size
        privateAppsButton.text = if (count == 0) "Private Apps auswählen" else "Private Apps ($count)"
        val on = PrivacyAccessibilityService.isEnabled(this)
        accessibilityButton.visibility = if (on) View.GONE else View.VISIBLE
        privacyStatus.text = when {
            on -> "✓ Private Apps werden am PC automatisch schwarz."
            count > 0 -> "⚠ Bedienungshilfe ist aus – private Apps sind am PC gerade NICHT geschützt."
            else -> "Für Private Apps einmalig die Bedienungshilfe „Phone Mirror – Private Apps“ einschalten."
        }
        privacyStatus.setTextColor(if (!on && count > 0) Color.rgb(255, 170, 80) else Color.rgb(170, 170, 170))
    }

    private fun openAccessibilitySettings() {
        val component = android.content.ComponentName(this, PrivacyAccessibilityService::class.java)
        val direct = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, component.flattenToString())
        runCatching { startActivity(direct) }
            .onFailure { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    override fun onStart() {
        super.onStart()
        finder.start()
        watchJob = scope.launch { finder.pcs.collect { updatePcs(it) } }
    }

    override fun onStop() {
        watchJob?.cancel()
        finder.stop()
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(20))
            setBackgroundColor(Color.rgb(18, 18, 18))
        }
        fun label(text: String, size: Float = 15f, bold: Boolean = false) = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(Color.rgb(235, 235, 235))
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(4))
        }
        root.addView(label("Phone Mirror", 24f, true))
        status = label("Suche PC im WLAN …", 15f)
        root.addView(status)

        root.addView(label("PC", 13f, true))
        pcGroup = RadioGroup(this)
        root.addView(pcGroup)

        startButton = Button(this).apply {
            text = "Spiegeln starten"
            setOnClickListener { onStartStop() }
        }
        root.addView(startButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })

        root.addView(label("Ton", 13f, true))
        val audioSwitch = Switch(this).apply {
            text = "Ton nur am PC (Handy stumm)"
            setTextColor(Color.rgb(235, 235, 235))
            isChecked = prefs.audioMode == "pc_only"
            setOnCheckedChangeListener { _, on -> Controller.setAudioMode(this@MainActivity, if (on) "pc_only" else "both") }
        }
        root.addView(audioSwitch)

        root.addView(label("Qualität", 13f, true))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, presetLabels)
            setSelection(presetKeys.indexOf(prefs.preset).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) =
                    Controller.setQuality(this@MainActivity, presetKeys[pos])
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        root.addView(spinner)

        root.addView(label("Privatsphäre", 13f, true))
        privateAppsButton = Button(this).apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, PrivateAppsActivity::class.java)) }
        }
        root.addView(privateAppsButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        privacyStatus = label("", 13f)
        root.addView(privacyStatus)
        accessibilityButton = Button(this).apply {
            text = "Bedienungshilfe einschalten"
            setOnClickListener { openAccessibilitySettings() }
        }
        root.addView(accessibilityButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.addView(label(HINT, 12f).apply { setTextColor(Color.rgb(160, 160, 160)); gravity = Gravity.START })
        return ScrollView(this).apply { addView(root); setBackgroundColor(Color.rgb(18, 18, 18)) }
    }

    private fun updatePcs(list: List<PcInfo>) {
        pcs = list
        pcGroup.removeAllViews()
        list.forEachIndexed { i, pc ->
            pcGroup.addView(RadioButton(this).apply {
                id = i + 1; text = pc.name; setTextColor(Color.WHITE)
                setOnClickListener { prefs.lastPcId = pc.id }
            })
        }
        val idx = list.indexOfFirst { it.id == prefs.lastPcId }.takeIf { it >= 0 } ?: if (list.size == 1) 0 else -1
        if (idx >= 0) pcGroup.check(idx + 1)
        if (Controller.state.value is SessionUi.Idle) {
            status.text = if (list.isEmpty()) "Suche PC im WLAN … (läuft Phone Mirror auf dem PC?)" else "Bereit."
        }
    }

    private fun selectedPc(): PcInfo? = pcs.getOrNull(pcGroup.checkedRadioButtonId - 1)

    private fun onStartStop() {
        if (Controller.state.value is SessionUi.Running || Controller.state.value is SessionUi.Connecting) {
            Controller.stop(this); return
        }
        val pc = selectedPc() ?: run { status.text = "Kein PC gefunden oder ausgewählt."; return }
        prefs.lastPcId = pc.id
        Controller.start(this, pc)
    }

    private fun render(s: SessionUi) {
        status.text = s.text
        startButton.text = if (s is SessionUi.Running || s is SessionUi.Connecting) "Spiegeln stoppen" else "Spiegeln starten"
    }

    companion object {
        const val HINT = "Hinweise: Apps mit Kopierschutz (z. B. Banking, Netflix) erscheinen schwarz. " +
            "Manche Apps erlauben keine Tonaufnahme und bleiben stumm. Anrufe, Klingelton und die meisten " +
            "Benachrichtigungstöne werden nie übertragen. Tipp: Beim Start „Eine App teilen“ wählen, dann sieht " +
            "niemand deine Benachrichtigungen."
    }
}
