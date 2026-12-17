package dev.phonemirror.protocol

import org.json.JSONObject

/** JSON payloads, compact, keys in PROTOCOL.md order. Built by hand to keep the key order stable. */
private fun q(s: String) = JSONObject.quote(s)

data class Hello(val v: Int, val deviceId: String, val deviceName: String) {
    fun toJson() = """{"v":$v,"deviceId":${q(deviceId)},"deviceName":${q(deviceName)}}"""
}

data class HelloAck(val accepted: Boolean, val reason: String?) {
    companion object {
        fun fromJson(s: String): HelloAck {
            val o = JSONObject(s)
            return HelloAck(o.getBoolean("accepted"), if (o.isNull("reason")) null else o.getString("reason"))
        }
    }
}

data class VideoFormat(val width: Int, val height: Int) {
    fun toJson() = """{"width":$width,"height":$height}"""
}

data class AudioFormat(val sampleRate: Int = 48000, val channels: Int = 2, val encoding: String = "s16le") {
    fun toJson() = """{"sampleRate":$sampleRate,"channels":$channels,"encoding":${q(encoding)}}"""
}

data class Control(
    val cmd: String,
    val preset: String? = null,
    val mode: String? = null,
    val visible: Boolean? = null,
    val on: Boolean? = null,
) {
    fun toJson(): String = buildString {
        append("{\"cmd\":").append(q(cmd))
        preset?.let { append(",\"preset\":").append(q(it)) }
        mode?.let { append(",\"mode\":").append(q(it)) }
        visible?.let { append(",\"visible\":").append(it) }
        on?.let { append(",\"on\":").append(it) }
        append('}')
    }

    fun toFrame() = Frame.json(FrameType.CONTROL, toJson())

    companion object {
        fun fromJson(s: String): Control {
            val o = JSONObject(s)
            return Control(
                o.getString("cmd"),
                o.optString("preset").ifEmpty { null },
                o.optString("mode").ifEmpty { null },
                if (o.has("visible")) o.getBoolean("visible") else null,
                if (o.has("on")) o.getBoolean("on") else null,
            )
        }
    }
}
