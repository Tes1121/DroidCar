package io.github.ezn24.droidcar.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the pacer's policy: the two rules that decide whether a capture block reaches the car intact.
 *
 * Background (2026-12-14, Deepal S07): the capture handed ~50 frames over at once against a 24-message ack window, so
 * "dropped 340, refused by the window 340" in 22 s - 6.8 s of audio lost, heard as sound cutting in and out. Pacing
 * one frame per frame duration is what fixes it; catching up too eagerly would just refill the window.
 */
class AudioFramePacerTest {
    @Test
    fun aStallIsSkippedInsteadOfBurstingTheWholeBacklog() {
        // Behind by 1 s at 20 ms frames = 50 frames of backlog, but only a small burst is worth sending.
        assertEquals(3, AudioFramePacer.catchUpFrames(1_000, 20))
        // Nothing behind: no burst.
        assertEquals(0, AudioFramePacer.catchUpFrames(0, 20))
        assertEquals(0, AudioFramePacer.catchUpFrames(-50, 20))
        // Just a frame late: one frame, not a burst.
        assertEquals(1, AudioFramePacer.catchUpFrames(20, 20))
    }

    @Test
    fun theCatchUpBurstStaysWellInsideTheAckWindow() {
        // The car's window was 24 messages; a burst must never approach it or it is refused again.
        val worstCase = AudioFramePacer.catchUpFrames(60_000, 5)
        assertTrue("catch-up must stay a small burst, was $worstCase", worstCase <= 4)
    }

    @Test
    fun theQueueIsWorthMoreThanOneCaptureBlock() {
        // A Shizuku capture block measured ~50 frames; the queue holds half a second, which is enough for the
        // overflow route to stay rare without adding audible latency.
        assertTrue(AudioFramePacer.CAPACITY >= 20)
        assertTrue("buffer must stay well under a second", AudioFramePacer.CAPACITY * AudioFramePacer.FRAME_MS < 1000)
    }

    @Test
    fun aFrameWaitsAboutOneCarBufferButNoLonger() {
        // Long enough for the car's own buffering (~100 ms), short enough that late audio is dropped rather than played.
        assertTrue(AudioFramePacer.MAX_WAIT_MS in 50L..250L)
    }
}
