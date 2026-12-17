package dev.phonemirror.ui

import android.content.Context
import dev.phonemirror.Prefs
import dev.phonemirror.net.PcInfo
import dev.phonemirror.net.StreamClient
import dev.phonemirror.protocol.Framing
import dev.phonemirror.protocol.Hello
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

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
    private var client: StreamClient? = null

    fun start(ctx: Context, pc: PcInfo) {
        state.value = SessionUi.Connecting
        val prefs = Prefs(ctx)
        scope.launch {
            try {
                val c = StreamClient()
                val ack = c.connect(pc, Hello(Framing.PROTOCOL_VERSION, prefs.deviceId, deviceName()))
                if (!ack.accepted) {
                    state.value = SessionUi.Failed(refusal(ack.reason)); return@launch
                }
                client = c
                state.value = SessionUi.Running(pc.name)
                c.closed.collect { if (it && state.value is SessionUi.Running) state.value = SessionUi.Failed("Verbindung verloren.") }
            } catch (e: Exception) {
                state.value = SessionUi.Failed("Verbindung fehlgeschlagen: ${e.message}")
            }
        }
    }

    fun stop(ctx: Context) {
        client?.close(); client = null
        state.value = SessionUi.Idle
    }

    fun setAudioMode(ctx: Context, mode: String) { Prefs(ctx).audioMode = mode }
    fun setQuality(ctx: Context, preset: String) { Prefs(ctx).preset = preset }

    fun refusal(reason: String?) = when (reason) {
        "busy" -> "Der PC spiegelt gerade schon ein anderes Handy."
        "denied" -> "Der PC hat die Verbindung abgelehnt."
        "version" -> "PC-Programm und App passen nicht zusammen – bitte beide aktualisieren."
        else -> "Der PC hat die Verbindung abgelehnt."
    }

    fun deviceName(): String =
        "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}"
}
