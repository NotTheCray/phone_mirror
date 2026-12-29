package dev.phonemirror.tile

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.phonemirror.service.MirrorService
import dev.phonemirror.ui.ConsentActivity
import dev.phonemirror.ui.Controller
import dev.phonemirror.ui.SessionUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Quick Settings tile: tap to start mirroring to the last PC, tap again to stop. */
class MirrorTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onStartListening() {
        job = scope.launch { Controller.state.collect { render(it) } }
    }

    override fun onStopListening() { job?.cancel() }

    private fun render(s: SessionUi) {
        val tile = qsTile ?: return
        val active = s is SessionUi.Running || s is SessionUi.Connecting
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Phone Mirror"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (active) s.text(this) else null
        tile.updateTile()
    }

    override fun onClick() {
        val s = Controller.state.value
        if (s is SessionUi.Running || s is SessionUi.Connecting) {
            MirrorService.stop(this); return
        }
        val intent = ConsentActivity.intent(this, null)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
        }
    }
}
