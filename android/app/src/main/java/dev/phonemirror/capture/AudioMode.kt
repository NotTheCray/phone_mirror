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
    private var savedVolume: Int? = null

    fun apply(mode: String) {
        if (mode == "pc_only") {
            if (savedVolume == null) savedVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
        } else restore()
    }

    fun restore() {
        savedVolume?.let { v -> runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } }
        savedVolume = null
    }
}
