package dev.phonemirror.session

enum class Preset(val key: String, val maxLongSide: Int, val fps: Int, val bitrate: Int) {
    SHARP("sharp", 1920, 60, 12_000_000),
    SMOOTH("smooth", 1600, 60, 8_000_000),
    FAST("fast", 1280, 60, 6_000_000),
    SAVER("saver", 960, 30, 3_000_000);

    /**
     * Encoder size: long side ≤ [maxLongSide], never upscaled, aspect kept, both sides multiples of 16.
     * Short side = floor16(short × scale); long side = floor16(short side × srcLong / srcShort).
     */
    fun sizeFor(srcW: Int, srcH: Int): Pair<Int, Int> {
        val long = maxOf(srcW, srcH); val short = minOf(srcW, srcH)
        val scale = minOf(1.0, maxLongSide.toDouble() / long)
        val s = floor16(short * scale)
        val l = floor16(s.toDouble() * long / short)
        return if (srcW <= srcH) s to l else l to s
    }

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key } ?: FAST
        private fun floor16(v: Double) = (v.toInt() / 16) * 16
    }
}
