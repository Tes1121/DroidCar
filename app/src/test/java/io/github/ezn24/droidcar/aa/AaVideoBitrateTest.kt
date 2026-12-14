package io.github.ezn24.droidcar.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AaVideoBitrateTest {
    @Test
    fun initialBitrateScalesWithFpsAndLinkCaps() {
        val lowRes30 = AaVideoBitrate.initialBitrate(800, 480, 30, wireless = true)
        val hd30Wireless = AaVideoBitrate.initialBitrate(1280, 720, 30, wireless = true)
        val hd60Wireless = AaVideoBitrate.initialBitrate(1280, 720, 60, wireless = true)
        val fhd60Wireless = AaVideoBitrate.initialBitrate(1920, 1080, 60, wireless = true)
        val fhd60Usb = AaVideoBitrate.initialBitrate(1920, 1080, 60, wireless = false)

        assertTrue(lowRes30 >= AaVideoBitrate.MIN_BITRATE)
        assertTrue(hd60Wireless > hd30Wireless)
        assertEquals(AaVideoBitrate.WIRELESS_MAX_BITRATE, fhd60Wireless)
        assertTrue(fhd60Usb > fhd60Wireless)
        assertTrue(fhd60Usb <= AaVideoBitrate.USB_MAX_BITRATE)
    }

    @Test
    fun stepsDownQuicklyOnCongestionAndFloorsAtMin() {
        val ctrl = AaVideoBitrate(initial = 5_000_000, maxBitrate = AaVideoBitrate.WIRELESS_MAX_BITRATE)
        val down1 = ctrl.step(pendingFrames = 3, congestionDrops = 0, ackLatencyMs = 40, sendLatencyMs = 10)
        assertEquals(3_500_000, down1)

        val down2 = ctrl.step(pendingFrames = 0, congestionDrops = 1, ackLatencyMs = 40, sendLatencyMs = 10)
        assertEquals(2_450_000, down2)

        val down3 = ctrl.step(pendingFrames = 0, congestionDrops = 1, ackLatencyMs = 160, sendLatencyMs = 10)
        assertEquals(1_715_000, down3)

        val down4 = ctrl.step(pendingFrames = 0, congestionDrops = 1, ackLatencyMs = 40, sendLatencyMs = 70)
        assertEquals(AaVideoBitrate.MIN_BITRATE, down4)

        // Already at floor -> no further notification.
        assertNull(ctrl.step(pendingFrames = 4, congestionDrops = 2, ackLatencyMs = 200, sendLatencyMs = 90))
    }

    @Test
    fun holdsCooldownThenRampsUpGraduallyUpToCap() {
        val cap = 4_000_000
        val ctrl = AaVideoBitrate(initial = 3_000_000, maxBitrate = cap)

        // Drop once -> 2_100_000 with 3 ticks of cooldown.
        assertEquals(2_100_000, ctrl.step(pendingFrames = 3, congestionDrops = 0, ackLatencyMs = 30, sendLatencyMs = 10))
        repeat(3) {
            assertNull("cooldown tick $it must hold bitrate steady", ctrl.step(0, 0, 30, 5))
        }
        // First 4 healthy ticks after cooldown do not ramp up yet.
        repeat(4) {
            assertNull("healthy tick $it should wait for 5 sustained ticks", ctrl.step(0, 0, 30, 5))
        }
        // 5th healthy tick steps up +12%.
        val up = ctrl.step(0, 0, 30, 5)
        assertEquals(2_352_000, up)
        assertEquals(2_352_000, ctrl.current)

        // Ramp until capped.
        repeat(40) { ctrl.step(0, 0, 20, 5) }
        assertEquals(cap, ctrl.current)
    }

    @Test
    fun latencyLimitsTriggerIndependentlyAtTheBoundary() {
        for ((ack, send) in listOf(150L to 0L, 0L to 60L)) {
            val ctrl = AaVideoBitrate(5_000_000, AaVideoBitrate.WIRELESS_MAX_BITRATE)
            assertNull(ctrl.step(2, 0, 149, 59))
            assertEquals(3_500_000, ctrl.step(0, 0, ack, send))
        }
    }

    @Test
    fun unchangedDropCountAllowsRecoveryOnlyAfterConsecutiveHealthyTicks() {
        val ctrl = AaVideoBitrate(5_000_000, AaVideoBitrate.WIRELESS_MAX_BITRATE)
        assertEquals(3_500_000, ctrl.step(0, 2, 0, 0))
        repeat(3 + 4) { assertNull(ctrl.step(0, 2, 60, 24)) }
        assertNull(ctrl.step(0, 2, 60, 25))
        repeat(4) { assertNull(ctrl.step(0, 2, 60, 24)) }
        assertEquals(3_920_000, ctrl.step(0, 2, 60, 24))
    }
}
