package dev.phonemirror.privacy

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PrivacyStateTest {
    private val gmail = "com.google.android.gm"
    private val launcher = "com.sec.android.app.launcher"

    @Test
    fun privateAppOnScreenIsPrivate() {
        val p = PrivacyState().apply { setPrivateApps(setOf(gmail)) }
        p.onVisibleApps(setOf(gmail))
        assertTrue(p.isPrivate.value)
        p.onVisibleApps(setOf(launcher))
        assertFalse(p.isPrivate.value)
    }

    @Test
    fun anyVisiblePrivateWindowCounts() { // split screen / pop-up view
        val p = PrivacyState().apply { setPrivateApps(setOf(gmail)) }
        p.onVisibleApps(setOf("com.android.chrome", gmail))
        assertTrue(p.isPrivate.value)
    }

    @Test
    fun changingTheListAppliesImmediately() {
        val p = PrivacyState()
        p.onVisibleApps(setOf(gmail))
        assertFalse(p.isPrivate.value)
        p.setPrivateApps(setOf(gmail))
        assertTrue(p.isPrivate.value)
        p.setPrivateApps(emptySet())
        assertFalse(p.isPrivate.value)
    }

    @Test
    fun noAppWindowKeepsTheLastState() { // transitions can briefly report no app window
        val p = PrivacyState().apply { setPrivateApps(setOf(gmail)) }
        p.onVisibleApps(setOf(gmail))
        p.onVisibleApps(emptySet())
        assertTrue(p.isPrivate.value)
    }
}
