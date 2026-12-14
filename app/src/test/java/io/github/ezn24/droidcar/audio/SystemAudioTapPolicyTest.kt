package io.github.ezn24.droidcar.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pins the tap's restart policy and verifies recovery across transient Shizuku restarts as well as clean shutdown of
 * both the pump and heartbeat threads after [SystemAudioTap.MAX_RESTARTS].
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

    @Test
    fun recoversAcrossTransientNullReopensWithoutGivingUp() {
        val frameSize = 48_000 * 20 / 1000 * 2 * 2
        val attempts = AtomicInteger(0)
        val received = CopyOnWriteArrayList<Byte>()
        val deaths = CopyOnWriteArrayList<String>()
        val gotSecondFrame = CountDownLatch(2)
        val tailBlocked = CountDownLatch(1)
        val tap =
            SystemAudioTap(
                sampleRate = 48_000,
                channels = 2,
                log = {},
                onDeath = { deaths += it },
                onPcm = { pcm ->
                    received += pcm[0]
                    gotSecondFrame.countDown()
                },
                openStream = {
                    when (attempts.getAndIncrement()) {
                        0 -> ByteArrayInputStream(ByteArray(frameSize) { 1 })
                        1, 2 -> null // transient service restart
                        3 -> ByteArrayInputStream(ByteArray(frameSize) { 2 })
                        else ->
                            object : InputStream() {
                                override fun read(): Int {
                                    try {
                                        tailBlocked.await(2, TimeUnit.SECONDS)
                                    } catch (_: InterruptedException) {
                                    }
                                    return -1
                                }
                            }
                    }
                },
                backoffMs = 5L,
                heartbeatMs = 1_000L,
            )
        assertTrue(tap.start())
        try {
            assertTrue("tap should recover across null reopens and emit second frame", gotSecondFrame.await(3, TimeUnit.SECONDS))
            assertEquals(listOf(1.toByte(), 2.toByte()), received.toList())
            assertTrue("expected onDeath callback", deaths.isNotEmpty())
            assertTrue("expected restartCount >= 3, got ${tap.restartCount}", tap.restartCount >= 3)
            assertTrue(tap.isRunning)
        } finally {
            tailBlocked.countDown()
            tap.stop()
        }
        assertFalse(tap.isRunning)
    }

    @Test
    fun givesUpAfterMaxRestartsAndStopsHeartbeat() {
        val frameSize = 48_000 * 20 / 1000 * 2 * 2
        val attempts = AtomicInteger(0)
        val logs = CopyOnWriteArrayList<String>()
        val gaveUpLatch = CountDownLatch(1)
        val tap =
            SystemAudioTap(
                sampleRate = 48_000,
                channels = 2,
                log = { msg ->
                    logs += msg
                    if (msg.contains("giving up")) gaveUpLatch.countDown()
                },
                onPcm = {},
                openStream = {
                    if (attempts.getAndIncrement() == 0) ByteArrayInputStream(ByteArray(frameSize) { 3 }) else null
                },
                backoffMs = 5L,
                heartbeatMs = 15L,
            )
        assertTrue(tap.start())
        assertTrue("expected tap to give up after MAX_RESTARTS", gaveUpLatch.await(3, TimeUnit.SECONDS))
        val deadline = System.currentTimeMillis() + 1_000
        while (tap.isRunning && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertFalse("tap must stop running after giving up so heartbeat terminates", tap.isRunning)
        assertEquals(SystemAudioTap.MAX_RESTARTS, tap.restartCount)
        val logCountAtStop = logs.size
        Thread.sleep(60)
        assertEquals("heartbeat must not log after tap stopped", logCountAtStop, logs.size)
    }
}
