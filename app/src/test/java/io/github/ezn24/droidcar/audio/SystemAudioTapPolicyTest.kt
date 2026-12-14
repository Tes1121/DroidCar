package io.github.ezn24.droidcar.audio

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tap's restart policy is the only part that can be pinned without a Shizuku service and a running capture,
 * so it lives here: those are exactly the numbers that decide whether a session recovers or gives up
 * (2026-12-14 field report, sound cutting in and out).
 */
class SystemAudioTapPolicyTest {
    @Test
    fun aPipeThatKeepsDyingIsGivenUpOnRatherThanRetriedForever() {
        // A handful of reopens is worth trying; the limit must exist at all, or a dead capture spins forever.
        assertTrue(SystemAudioTap.MAX_RESTARTS in 1..10)
        assertTrue(SystemAudioTap.MAX_RESTARTS == 5)
    }

    @Test
    fun theFlowReportComesBeforeANormalSessionWouldLookSilent() {
        // The old reader only logged every 3000 frames (60 s); a 20 s session showed frame 1 and nothing else.
        assertTrue("report must be well under a minute", SystemAudioTap.HEARTBEAT_MS <= 20_000L)
        assertTrue("and not so often that it floods the log", SystemAudioTap.HEARTBEAT_MS >= 5_000L)
    }

    @Test
    fun theBackoffLeavesRoomForTheRecorderToTearDown() {
        // startAudioCapture stops the previous recorder first; reopening instantly hits that teardown.
        assertTrue(SystemAudioTap.RESTART_BACKOFF_MS >= 100L)
    }
}
