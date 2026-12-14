package io.github.ezn24.droidcar.audio

/**
 * System output PCM through the Shizuku service (REMOTE_SUBMIX, never the microphone) for the non-CarPlay protocols.
 * Delivers 16-bit little-endian interleaved frames of [frameMs]; all-zero frames are skipped so a receiver's media
 * stream can idle while nothing plays.
 *
 * Two failures used to be invisible here (2026-12-14, Deepal S07 Android Auto field report: sound cutting in and out
 * with nothing in the log):
 *  - the reader printed a line only on frame 1 and every 3000 frames (60 s), so any shorter session could not tell
 *    "audio flowed" from "the pipe stalled at the first frame";
 *  - a dead pipe (Shizuku service restart, AudioRecord failure, capture policy change) just left the loop, and the
 *    session stayed up with the car hearing nothing until the user reconnected.
 * [HEARTBEAT_MS] now reports the flow even for a short session, and a dead pipe is reopened in place.
 */
class SystemAudioTap(
    private val sampleRate: Int,
    private val channels: Int,
    private val log: (String) -> Unit,
    private val frameMs: Int = 20,
    /**
     * Called on the reader thread when the capture pipe ended by itself, before the capture is reopened. The session
     * owner uses it to tell "the car stopped sending" from "our capture died" (the former is a head-unit problem, the
     * latter is ours).
     */
    private val onDeath: (String) -> Unit = {},
    private val onPcm: (ByteArray) -> Unit,
) {
    companion object {
        /** Flow report interval; independent of the frame count, so a 20 s session shows its numbers too. */
        const val HEARTBEAT_MS = 15_000L

        /** A pipe that keeps dying is not worth fighting for: the app still has the phone's own output. */
        const val MAX_RESTARTS = 5

        /** Give the Shizuku service a moment between attempts (its recorder teardown is not instant). */
        const val RESTART_BACKOFF_MS = 400L
    }

    @Volatile private var thread: Thread? = null

    @Volatile private var heartbeat: Thread? = null

    @Volatile private var running = false

    /** Frames handed to [onPcm] (non-silent) and frames skipped as all-zero, both since [start]. */
    @Volatile private var frames = 0L

    @Volatile private var silentFrames = 0L

    /** Reopens of the capture pipe after it ended on its own. */
    @Volatile private var restarts = 0

    /** Last non-silent frame (wall clock): how long the car has heard nothing. */
    @Volatile private var lastLoudAt = 0L

    fun start(): Boolean {
        if (running) return true
        val first = openPipe() ?: return false
        frames = 0L
        silentFrames = 0L
        restarts = 0
        lastLoudAt = System.currentTimeMillis()
        running = true
        thread =
            Thread({ pump(first) }, "system-audio-tap").apply {
                isDaemon = true
                start()
            }
        heartbeat =
            Thread({ report() }, "system-audio-heartbeat").apply {
                isDaemon = true
                start()
            }
        return true
    }

    /** Opens a capture pipe through the Shizuku service; null when that is impossible right now. */
    private fun openPipe(): android.os.ParcelFileDescriptor? {
        val service =
            io.github.ezn24.droidcar.shizuku.CarInputClient.service ?: run {
                log("AUDIO: no Shizuku service, music stays on the phone")
                return null
            }
        // startAudioCapture tears the previous recorder down itself, so reopening after a death is safe.
        return runCatching { service.startAudioCapture(sampleRate, channels) }
            .onFailure { log("AUDIO: system audio capture unavailable: ${it.message}") }
            .getOrNull()
    }

    private fun pump(first: android.os.ParcelFileDescriptor) {
        var pipe: android.os.ParcelFileDescriptor? = first
        while (running) {
            val current =
                pipe ?: run {
                    log("AUDIO: system audio capture is gone (service restart?) - music stays on the phone")
                    return
                }
            pipe = null
            val frame = ByteArray(sampleRate * frameMs / 1000 * channels * 2)
            val input = android.os.ParcelFileDescriptor.AutoCloseInputStream(current)
            var ended = "pipe ended"
            try {
                while (running) {
                    if (readPcmFrame(input, frame) < 0) break
                    if (frame.any { it.toInt() != 0 }) {
                        lastLoudAt = System.currentTimeMillis()
                        frames++
                        onPcm(frame.copyOf().also { AudioGain.applyMedia(it, 0, it.size) })
                    } else {
                        silentFrames++
                    }
                }
            } catch (t: Throwable) {
                ended = "read failed: ${t.message}"
            } finally {
                runCatching { input.close() }
            }
            // A stop() (session teardown) closes the pipe too: only an end while still running is a death.
            if (!running) return
            val reason = "$ended after ${frames} frames (${silentFrames} silent)"
            log("AUDIO: system audio $reason - reopening the capture")
            onDeath(reason)
            restarts++
            if (restarts > MAX_RESTARTS) {
                log("AUDIO: the capture pipe died ${restarts - 1} times, giving up; the car keeps the picture only")
                return
            }
            try {
                Thread.sleep(RESTART_BACKOFF_MS)
            } catch (_: InterruptedException) {
                return
            }
            pipe =
                openPipe() ?: run {
                    log("AUDIO: the capture pipe could not be reopened, the car gets no sound from here on")
                    return
                }
            // stop() may have run while the pipe was being opened: do not leave a live recorder behind.
            if (!running) {
                runCatching { pipe?.close() }
                runCatching { io.github.ezn24.droidcar.shizuku.CarInputClient.service?.stopAudioCapture() }
                return
            }
        }
    }

    /**
     * Flow report for the session log: the difference since the previous report tells "the car stopped sending" from
     * "our capture stalled", which the frame-count lines could not within a session shorter than a minute.
     */
    private fun report() {
        var previousFrames = 0L
        var previousSilent = 0L
        while (running) {
            try {
                Thread.sleep(HEARTBEAT_MS)
            } catch (_: InterruptedException) {
                return
            }
            if (!running) return
            val sent = frames
            val silent = silentFrames
            val quietMs = System.currentTimeMillis() - lastLoudAt
            log(
                "AUDIO: tap alive - $sent frames (+${sent - previousFrames}), $silent silent (+${silent - previousSilent}), " +
                    "no sound for ${quietMs / 1000}s, restarts $restarts",
            )
            previousFrames = sent
            previousSilent = silent
        }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching {
            io.github.ezn24.droidcar.shizuku.CarInputClient.service
                ?.stopAudioCapture()
        }
        thread?.interrupt()
        thread = null
        heartbeat?.interrupt()
        heartbeat = null
    }
}
