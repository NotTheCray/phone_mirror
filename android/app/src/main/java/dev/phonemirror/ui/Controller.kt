package dev.phonemirror.ui

import android.content.Context
import dev.phonemirror.net.PcInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

sealed class SessionUi(val text: String) {
    object Idle : SessionUi("Bereit.")
    object Connecting : SessionUi("Verbinde …")
    class Running(pcName: String) : SessionUi("Spiegelt an $pcName")
    class Failed(msg: String) : SessionUi(msg)
}

/** App-wide session entry point used by the activity and the Quick Settings tile. */
object Controller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val state = MutableStateFlow<SessionUi>(SessionUi.Idle)
    /** Current audio mode; the running service applies changes live. */
    val audioMode = MutableStateFlow("both")
    /** Current quality preset key; the running service applies changes live. */
    val preset = MutableStateFlow("fast")

    /** Asks for capture consent, then [dev.phonemirror.service.MirrorService] connects and runs the session. */
    fun start(ctx: Context, pc: PcInfo?) {
        state.value = SessionUi.Connecting
        ctx.startActivity(ConsentActivity.intent(ctx, pc))
    }

    fun stop(ctx: Context) {
        dev.phonemirror.service.MirrorService.stop(ctx)
    }

    fun setAudioMode(ctx: Context, mode: String) { dev.phonemirror.Prefs(ctx).audioMode = mode; audioMode.value = mode }
    fun setQuality(ctx: Context, key: String) { dev.phonemirror.Prefs(ctx).preset = key; preset.value = key }

    fun refusal(reason: String?) = when (reason) {
        "busy" -> "Der PC spiegelt gerade schon ein anderes Handy."
        "denied" -> "Der PC hat die Verbindung abgelehnt."
        "version" -> "PC-Programm und App passen nicht zusammen – bitte beide aktualisieren."
        else -> "Der PC hat die Verbindung abgelehnt."
    }

    fun deviceName(): String =
        "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}"
}
