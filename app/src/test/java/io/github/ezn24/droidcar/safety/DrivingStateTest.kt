package io.github.ezn24.droidcar.safety

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingStateTest {
    @Test
    fun entersAtThresholdAndHoldsThroughTrafficLight() {
        val h = DrivingHysteresis()
        assertFalse(h.update(7.9f, 0L))
        assertTrue(h.update(8f, 1_000L))
        // Stopped at a light: still driving until the exit hold elapses.
        assertTrue(h.update(0f, 2_000L))
        assertTrue(h.update(0f, 9_999L))
        assertFalse(h.update(0f, 10_000L))
    }

    @Test
    fun creepingBetweenThresholdsKeepsDriving() {
        val h = DrivingHysteresis()
        assertTrue(h.update(30f, 0L))
        assertTrue(h.update(5f, 1_000L))
        assertTrue(h.update(5f, 60_000L))
    }

    @Test
    fun staleFixReleasesRestriction() {
        val h = DrivingHysteresis()
        assertTrue(h.update(50f, 0L))
        assertTrue(h.tick(15_000L))
        assertFalse(h.tick(15_001L))
    }

    @Test
    fun gateBlocksKnownChatAndVideoOnlyWhileDriving() {
        fun decide(
            pkg: String,
            category: Int = ApplicationInfo.CATEGORY_UNDEFINED,
            driving: Boolean = true,
            enabled: Boolean = true,
            isMap: Boolean = false,
            isMusic: Boolean = false,
            allowed: Set<String> = emptySet(),
        ) = AppGatePolicy.decide(pkg, category, isMap, isMusic, pkg == "io.github.ezn24.droidcar", driving, enabled, allowed)

        assertEquals(GateDecision.BLOCK_PARKED, decide("com.whatsapp"))
        assertEquals(GateDecision.BLOCK_PARKED, decide("com.google.android.youtube"))
        assertEquals(GateDecision.BLOCK_PARKED, decide("com.example.game", ApplicationInfo.CATEGORY_GAME))
        assertEquals(GateDecision.BLOCK_PARKED, decide("com.example.video", ApplicationInfo.CATEGORY_VIDEO))
        // Parked, disabled, allowlisted, map and music all pass.
        assertEquals(GateDecision.ALLOW, decide("com.whatsapp", driving = false))
        assertEquals(GateDecision.ALLOW, decide("com.whatsapp", enabled = false))
        assertEquals(GateDecision.ALLOW, decide("com.whatsapp", allowed = setOf("com.whatsapp")))
        assertEquals(GateDecision.ALLOW, decide("com.google.android.apps.maps", isMap = true))
        assertEquals(GateDecision.ALLOW, decide("com.spotify.music", isMusic = true))
        // Undeclared category passes: the gate is conservative, not a whitelist.
        assertEquals(GateDecision.ALLOW, decide("com.example.unknown"))
        assertEquals(GateDecision.ALLOW, decide("io.github.ezn24.droidcar"))
    }
}
