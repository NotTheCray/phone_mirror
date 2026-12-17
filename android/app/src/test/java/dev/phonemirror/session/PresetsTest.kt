package dev.phonemirror.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PresetsTest {
    @Test fun sizeForPortraitPhone() = assertEquals(576 to 1248, Preset.FAST.sizeFor(1440, 3120))
    @Test fun sizeForLandscapePhone() = assertEquals(1248 to 576, Preset.FAST.sizeFor(3120, 1440))
    @Test fun sizeForNoUpscale() = assertEquals(720 to 1600, Preset.SHARP.sizeFor(720, 1600))
    @Test fun fromKeyFallsBackToFast() {
        assertEquals(Preset.SAVER, Preset.fromKey("saver"))
        assertEquals(Preset.FAST, Preset.fromKey("nonsense"))
    }
}
