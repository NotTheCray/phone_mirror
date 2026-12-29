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
import dev.phonemirror.Prefs
import dev.phonemirror.R
import dev.phonemirror.net.PcFinder
import dev.phonemirror.net.PcInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Start/stop, PC picker, audio mode, quality, hints. */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: Prefs
    private lateinit var finder: PcFinder
    private lateinit var status: TextView
    private lateinit var pcGroup: RadioGroup
    private lateinit var startButton: Button
    private lateinit var privateApps: PrivateAppsSection
    private var pcs: List<PcInfo> = emptyList()
    private var watchJob: Job? = null

    val presetKeys = listOf("sharp", "smooth", "fast", "saver")
    private val presetLabels = listOf(R.string.quality_sharp, R.string.quality_smooth, R.string.quality_fast, R.string.quality_saver)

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
        privateApps.refresh()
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
        root.addView(label(getString(R.string.app_name), 24f, true))
        status = label(getString(R.string.searching), 15f)
        root.addView(status)

        root.addView(label(getString(R.string.pc), 13f, true))
        pcGroup = RadioGroup(this)
        root.addView(pcGroup)

        startButton = Button(this).apply {
            text = getString(R.string.start)
            setOnClickListener { onStartStop() }
        }
        root.addView(startButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })

        root.addView(label(getString(R.string.sound), 13f, true))
        val audioSwitch = Switch(this).apply {
            text = getString(R.string.sound_pc_only)
            setTextColor(Color.rgb(235, 235, 235))
            isChecked = prefs.audioMode == "pc_only"
            setOnCheckedChangeListener { _, on -> Controller.setAudioMode(this@MainActivity, if (on) "pc_only" else "both") }
        }
        root.addView(audioSwitch)

        root.addView(label(getString(R.string.quality), 13f, true))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, presetLabels.map(::getString))
            setSelection(presetKeys.indexOf(prefs.preset).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) =
                    Controller.setQuality(this@MainActivity, presetKeys[pos])
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        root.addView(spinner)

        privateApps = PrivateAppsSection(this).also { it.addTo(root) }

        root.addView(label(getString(R.string.hint), 12f).apply { setTextColor(Color.rgb(160, 160, 160)); gravity = Gravity.START })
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
            status.setText(if (list.isEmpty()) R.string.searching_hint else R.string.state_idle)
        }
    }

    private fun selectedPc(): PcInfo? = pcs.getOrNull(pcGroup.checkedRadioButtonId - 1)

    private fun onStartStop() {
        if (Controller.state.value is SessionUi.Running || Controller.state.value is SessionUi.Connecting) {
            Controller.stop(this); return
        }
        val pc = selectedPc() ?: run { status.setText(R.string.error_no_pc_selected); return }
        prefs.lastPcId = pc.id
        Controller.start(this, pc)
    }

    private fun render(s: SessionUi) {
        status.text = s.text(this)
        startButton.setText(if (s is SessionUi.Running || s is SessionUi.Connecting) R.string.stop else R.string.start)
    }
}
