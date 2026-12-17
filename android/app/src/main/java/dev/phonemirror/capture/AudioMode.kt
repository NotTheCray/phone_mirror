package dev.phonemirror.capture

import android.content.Context
import android.media.AudioManager

/**
 * "pc_only": phone speaker silent while mirroring, by setting the media volume to 0 and restoring it
 * afterwards. Playback capture is taken before the stream volume is applied on current Android
 * versions, so the PC still gets sound (to be confirmed on the device, see PROTOCOL.md Notes).
 * "both": phone volume untouched.
 */
class AudioMode(ctx: Context) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    // persisted, so a crash or kill never leaves the phone muted
    private val sp = ctx.getSharedPreferences("phonemirror", Context.MODE_PRIVATE)

    fun apply(mode: String) {
        if (mode == "pc_only") {
            if (!sp.contains(KEY)) sp.edit().putInt(KEY, am.getStreamVolume(AudioManager.STREAM_MUSIC)).commit()
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
        } else restore()
    }

    fun restore() {
        if (!sp.contains(KEY)) return
        val v = sp.getInt(KEY, 0)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
        sp.edit().remove(KEY).commit()
    }

    companion object {
        private const val KEY = "savedMediaVolume"
    }
}
