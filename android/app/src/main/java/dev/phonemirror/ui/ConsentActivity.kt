package dev.phonemirror.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast
import dev.phonemirror.Prefs
import dev.phonemirror.net.PcFinder
import dev.phonemirror.net.PcInfo
import dev.phonemirror.service.MirrorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Transparent activity: finds the PC (if not given), asks Android for capture consent and starts
 * [MirrorService]. Used by the main screen and the Quick Settings tile.
 */
class ConsentActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pc: PcInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = intent.getStringExtra(MirrorService.EXTRA_PC_HOST)
        if (host != null) {
            pc = PcInfo(
                intent.getStringExtra(MirrorService.EXTRA_PC_ID)!!, intent.getStringExtra(MirrorService.EXTRA_PC_NAME)!!,
                java.net.InetAddress.getByName(host), intent.getIntExtra(MirrorService.EXTRA_PC_PORT, 0),
            )
            askConsent()
        } else findPcThenAsk()
    }

    private fun findPcThenAsk() = scope.launch {
        val finder = PcFinder(this@ConsentActivity)
        val last = Prefs(this@ConsentActivity).lastPcId
        finder.start()
        val found = withTimeoutOrNull(3000) {
            finder.pcs.first { list -> list.any { it.id == last } }.first { it.id == last }
        } ?: finder.pcs.value.singleOrNull()
        finder.stop()
        if (found == null) {
            Toast.makeText(this@ConsentActivity, "Kein PC gefunden – bitte in der App auswählen.", Toast.LENGTH_LONG).show()
            startActivity(Intent(this@ConsentActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        } else {
            pc = found; askConsent()
        }
    }

    private fun askConsent() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val p = pc
        if (requestCode == REQUEST && resultCode == RESULT_OK && data != null && p != null) {
            startForegroundService(
                Intent(this, MirrorService::class.java)
                    .putExtra(MirrorService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(MirrorService.EXTRA_RESULT_DATA, data)
                    .putPcExtras(p),
            )
        } else {
            Controller.state.value = SessionUi.Idle
        }
        finish()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val REQUEST = 1

        fun Intent.putPcExtras(p: PcInfo): Intent = putExtra(MirrorService.EXTRA_PC_ID, p.id)
            .putExtra(MirrorService.EXTRA_PC_NAME, p.name)
            .putExtra(MirrorService.EXTRA_PC_HOST, p.host.hostAddress)
            .putExtra(MirrorService.EXTRA_PC_PORT, p.port)

        fun intent(ctx: Context, pc: PcInfo?): Intent =
            Intent(ctx, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
                if (pc != null) putPcExtras(pc)
            }
    }
}
