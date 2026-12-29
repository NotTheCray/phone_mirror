package dev.phonemirror.ui

import android.content.Context
import dev.phonemirror.R
import dev.phonemirror.net.PcInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

sealed class SessionUi(private val textId: Int, private vararg val args: Any?) {
    fun text(ctx: Context): String = ctx.getString(textId, *args)

    object Idle : SessionUi(R.string.state_idle)
    object Connecting : SessionUi(R.string.state_connecting)
    class Running(pcName: String) : SessionUi(R.string.state_running, pcName)
    class Failed(textId: Int, vararg args: Any?) : SessionUi(textId, *args)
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
        "busy" -> R.string.error_busy
        "version" -> R.string.error_version
        else -> R.string.error_denied
    }

    fun deviceName(): String =
        "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}"
}
