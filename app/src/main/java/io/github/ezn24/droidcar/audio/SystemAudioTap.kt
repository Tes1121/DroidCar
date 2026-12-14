package io.github.ezn24.droidcar.audio

import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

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
 * [HEARTBEAT_MS] now reports the flow even for a short session, and a dead pipe is reopened in place across
 * transient Shizuku restarts.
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
    private val openStream: (() -> InputStream?)? = null,
    private val stopCapture: (() -> Unit)? = null,
    private val backoffMs: Long = RESTART_BACKOFF_MS,
    private val heartbeatMs: Long = HEARTBEAT_MS,
) {
    companion object {
        /** Flow report interval; independent of the frame count, so a 20 s session shows its numbers too. */
        const val HEARTBEAT_MS = 15_000L

        /** A pipe that keeps dying is not worth fighting for: the app still has the phone's own output. */
        const val MAX_RESTARTS = 5

        /** Base backoff between reopen attempts (scales linearly to survive ~1-2 s Shizuku service restarts). */
        const val RESTART_BACKOFF_MS = 400L

        /** Sustained healthy frames (~60 s at 20 ms) before resetting the reopen attempt counter. */
        const val HEALTHY_RESET_FRAMES = 3_000L

        private val captureGeneration = AtomicLong(0)
    }

    private val lock = Any()

    @Volatile private var thread: Thread? = null

    @Volatile private var heartbeat: Thread? = null

    @Volatile private var running = false

    @Volatile private var activeGen = 0L

    /** Frames handed to [onPcm] (non-silent) and frames skipped as all-zero, both since [start]. */
    @Volatile private var frames = 0L

    @Volatile private var silentFrames = 0L

    /** Reopens of the capture pipe after it ended on its own. */
    @Volatile private var restarts = 0

    /** Last non-silent frame (monotonic ms): how long the car has heard nothing. */
    @Volatile private var lastLoudAt = 0L

    val isRunning: Boolean get() = running
    val restartCount: Int get() = restarts

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L

    fun start(): Boolean {
        synchronized(lock) {
            if (running) return true
        }
        val myGen = captureGeneration.incrementAndGet()
        val first = openInput() ?: return false
        synchronized(lock) {
            if (running) {
                runCatching { first.close() }
                return true
            }
            activeGen = myGen
            frames = 0L
            silentFrames = 0L
            restarts = 0
            lastLoudAt = nowMs()
            running = true
            thread =
                Thread({ pump(first, myGen) }, "system-audio-tap").apply {
                    isDaemon = true
                    start()
                }
            heartbeat =
                Thread({ report() }, "system-audio-heartbeat").apply {
                    isDaemon = true
                    start()
                }
        }
        return true
    }

    /** Opens a capture input stream through the injected source or Shizuku service; null when unavailable. */
    private fun openInput(): InputStream? {
        if (openStream != null) {
            return runCatching { openStream?.invoke() }
                .onFailure { log("AUDIO: system audio capture unavailable: ${it.message}") }
                .getOrNull()
        }
        val service =
            io.github.ezn24.droidcar.shizuku.CarInputClient.service ?: run {
                log("AUDIO: no Shizuku service, music stays on the phone")
                return null
            }
        // startAudioCapture tears the previous recorder down itself, so reopening after a death is safe.
        val pipe =
            runCatching { service.startAudioCapture(sampleRate, channels) }
                .onFailure { log("AUDIO: system audio capture unavailable: ${it.message}") }
                .getOrNull() ?: return null
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pipe)
    }

    private fun stopCaptureIfOwned(myGen: Long) {
        if (captureGeneration.get() != myGen) return
        if (stopCapture != null) {
            runCatching { stopCapture?.invoke() }
        } else {
            runCatching {
                io.github.ezn24.droidcar.shizuku.CarInputClient.service
                    ?.stopAudioCapture()
            }
        }
    }

    private fun pump(
        first: InputStream,
        myGen: Long,
    ) {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
        var input: InputStream = first
        try {
            while (running) {
                val frame = ByteArray(sampleRate * frameMs / 1000 * channels * 2)
                val pipeStartFrames = frames
                var ended = "pipe ended"
                try {
                    while (running) {
                        if (readPcmFrame(input, frame) < 0) break
                        if (frame.any { it.toInt() != 0 }) {
                            lastLoudAt = nowMs()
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
                val reason = "$ended after $frames frames ($silentFrames silent)"
                log("AUDIO: system audio $reason - reopening the capture")
                onDeath(reason)
                if (frames - pipeStartFrames >= HEALTHY_RESET_FRAMES) {
                    restarts = 0
                }
                var reopened: InputStream? = null
                while (running) {
                    if (restarts >= MAX_RESTARTS) {
                        log("AUDIO: the capture pipe died $restarts times, giving up; the car keeps the picture only")
                        return
                    }
                    restarts++
                    val waitMs = backoffMs * restarts
                    if (waitMs > 0L) {
                        try {
                            Thread.sleep(waitMs)
                        } catch (_: InterruptedException) {
                            return
                        }
                    }
                    if (!running) return
                    reopened = openInput()
                    if (reopened != null) break
                    log("AUDIO: capture reopen attempt $restarts/$MAX_RESTARTS failed")
                }
                if (!running) {
                    runCatching { reopened?.close() }
                    stopCaptureIfOwned(myGen)
                    return
                }
                input = reopened ?: return
            }
        } finally {
            synchronized(lock) {
                running = false
                val hb = heartbeat
                heartbeat = null
                hb?.interrupt()
                if (thread === Thread.currentThread()) thread = null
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
                Thread.sleep(heartbeatMs)
            } catch (_: InterruptedException) {
                return
            }
            if (!running) return
            val sent = frames
            val silent = silentFrames
            val quietMs = (nowMs() - lastLoudAt).coerceAtLeast(0L)
            log(
                "AUDIO: tap alive - $sent frames (+${sent - previousFrames}), $silent silent (+${silent - previousSilent}), " +
                    "no sound for ${quietMs / 1000}s, restarts $restarts",
            )
            previousFrames = sent
            previousSilent = silent
        }
    }

    fun stop() {
        val myGen: Long
        val t: Thread?
        val hb: Thread?
        synchronized(lock) {
            if (!running && thread == null && heartbeat == null) return
            running = false
            myGen = activeGen
            t = thread
            thread = null
            hb = heartbeat
            heartbeat = null
        }
        stopCaptureIfOwned(myGen)
        t?.interrupt()
        hb?.interrupt()
    }
}
