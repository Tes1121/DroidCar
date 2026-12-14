package io.github.ezn24.droidcar.aa

/**
 * Adaptive video bitrate controller for Android Auto (wireless and USB).
 *
 * Wireless head-unit links drop frames or stall acks if the bitrate sits near the Wi-Fi ceiling during map pans;
 * stepping down quickly on congestion and ramping back gradually during healthy windows keeps touch and motion
 * responsive instead of building up encoder/TCP backlog.
 */
class AaVideoBitrate(
    initial: Int,
    private val maxBitrate: Int,
) {
    var current: Int = initial.coerceIn(MIN_BITRATE, maxBitrate)
        private set

    private var lastCongestionDrops = 0L
    private var healthyTicks = 0
    private var cooldownTicks = 0

    /**
     * Advances one 1 s control tick from [net.prototux.aare.aap.channels.VideoChannel] metrics.
     * Returns the new bitrate in bps if it changed, or null to leave the encoder as is.
     */
    fun step(
        pendingFrames: Int,
        congestionDrops: Long,
        ackLatencyMs: Long,
        sendLatencyMs: Long,
    ): Int? {
        val newDrop = congestionDrops > lastCongestionDrops
        lastCongestionDrops = congestionDrops
        val congested = newDrop || pendingFrames >= 3 || ackLatencyMs >= 150L || sendLatencyMs >= 60L
        if (congested) {
            healthyTicks = 0
            cooldownTicks = 3
            val target = (current.toLong() * 70L / 100L).toInt().coerceAtLeast(MIN_BITRATE)
            if (target != current) {
                current = target
                return target
            }
            return null
        }
        if (cooldownTicks > 0) {
            cooldownTicks--
            return null
        }
        val healthy = pendingFrames == 0 && (ackLatencyMs == 0L || ackLatencyMs <= 60L) && sendLatencyMs < 25L
        if (healthy) {
            if (++healthyTicks >= 5) {
                healthyTicks = 0
                val target = (current.toLong() * 112L / 100L).toInt().coerceAtMost(maxBitrate)
                if (target != current) {
                    current = target
                    return target
                }
            }
        } else {
            healthyTicks = 0
        }
        return null
    }

    companion object {
        const val MIN_BITRATE = 1_500_000
        const val WIRELESS_MAX_BITRATE = 8_000_000
        const val USB_MAX_BITRATE = 10_000_000

        fun initialBitrate(
            width: Int,
            height: Int,
            fps: Int,
            wireless: Boolean,
        ): Int {
            val base = (width.toLong() * height * 4L).coerceIn(2_500_000L, 6_000_000L)
            val scaled = if (fps >= 45) base * 135L / 100L else base
            val cap = if (wireless) WIRELESS_MAX_BITRATE else USB_MAX_BITRATE
            return scaled.toInt().coerceIn(MIN_BITRATE, cap)
        }
    }
}
