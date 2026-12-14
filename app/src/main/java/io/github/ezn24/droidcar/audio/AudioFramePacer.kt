package io.github.ezn24.droidcar.audio

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Sends captured audio at the pace of the audio itself instead of as fast as it arrives (Android Auto and the other
 * non-CarPlay protocols).
 *
 * Field evidence (2026-12-14, Deepal S07, 48 kHz stereo, 20 ms frames):
 * ```
 * media sent 52, 23 acks, window 24, in flight 0,  dropped 105, refused by the window 105
 * media sent 50, 22 acks, window 24, in flight 28, dropped 340, refused by the window 340
 * ```
 * The Shizuku capture pipe hands frames over in blocks, so ~50 frames landed at once. The car's ack window is 24
 * messages and it answers about once a second, so every block overran the window and `AudioChannel.sendPcm` threw the
 * surplus away: roughly 6.8 s of audio lost in the first 22 s, audible as the sound cutting in and out. Pacing the
 * frames out one per [frameMs] keeps at most a couple in flight, so nothing is refused.
 *
 * A frame is dropped only when the window is still full after the whole audio budget has run out (the car really is
 * behind us) or when the queue overflows; both are counted and reported, so the log tells them apart from a stall.
 */
class AudioFramePacer(
    /** Frame duration of the audio being sent; the pacing interval. */
    private val frameMs: Int = FRAME_MS,
    private val log: (String) -> Unit,
    private val capacity: Int = CAPACITY,
) {
    companion object {
        /** 25 frames = 500 ms of buffer: absorbs one capture block without adding audible latency. */
        const val CAPACITY = 25

        const val FRAME_MS = 20

        /** Room for the car's own buffering before a waiting frame counts as late. */
        const val MAX_WAIT_MS = 150L

        /** Poll interval while the window is full; small enough not to add audible delay. */
        const val RETRY_MS = 2L

        /**
         * Frames to send on catching up after a stall: never more than this (a long stall skips audio instead of
         * bursting, which the car would refuse anyway). Pure, pinned by a unit test.
         */
        fun catchUpFrames(
            behindMs: Long,
            frameMs: Int,
            maxBurst: Int = 3,
        ): Int {
            if (behindMs <= 0 || frameMs <= 0) return 0
            return (behindMs / frameMs).toInt().coerceIn(0, maxBurst)
        }
    }

    private val queue = ArrayBlockingQueue<ByteArray>(capacity)

    @Volatile private var running = false

    private var thread: Thread? = null

    private var threadFrameMs: Int = frameMs

    /** Frames the car's ack window refused for longer than [MAX_WAIT_MS]. */
    @Volatile private var droppedLate = 0L

    /** Frames lost because the queue was full (a capture block longer than the buffer). */
    @Volatile private var droppedOverflow = 0L

    /** Frames skipped to catch up after the pacer itself fell behind wall time. */
    @Volatile private var skippedCatchUp = 0L

    val droppedByWindow: Long get() = droppedLate
    val droppedByOverflow: Long get() = droppedOverflow
    val skipped: Long get() = skippedCatchUp

    /** Frames waiting to go out; steady state is 0..3. */
    val pending: Int get() = queue.size

    /**
     * Starts the sender. [send] returns false when the car has no room right now; the frame is retried until
     * [MAX_WAIT_MS] of its own time runs out.
     */
    fun start(
        frameMs: Int = FRAME_MS,
        send: (ByteArray) -> Boolean,
    ): Boolean {
        if (running) return true
        threadFrameMs = frameMs.coerceIn(5, 100)
        running = true
        droppedLate = 0
        droppedOverflow = 0
        skippedCatchUp = 0
        thread =
            Thread({
                val tickNs = threadFrameMs * 1_000_000L
                var nextSendAt = System.nanoTime()
                while (running) {
                    val polled =
                        try {
                            queue.poll(200, TimeUnit.MILLISECONDS)
                        } catch (_: InterruptedException) {
                            return@Thread
                        }
                    if (polled == null) {
                        // Nothing captured: resync so a later block does not arrive as a burst.
                        nextSendAt = System.nanoTime()
                        continue
                    }
                    val frame = polled
                    // One frame per frame duration, whatever the capture did
                    val now = System.nanoTime()
                    if (now < nextSendAt) {
                        val sleepMs = ((nextSendAt - now) / 1_000_000L)
                        if (sleepMs > 0) {
                            try {
                                Thread.sleep(sleepMs)
                            } catch (_: InterruptedException) {
                                return@Thread
                            }
                        }
                    } else {
                        // Behind wall time: catch up with a small burst, then skip instead of sending stale audio
                        val behindMs = (now - nextSendAt) / 1_000_000L
                        val burst = catchUpFrames(behindMs, threadFrameMs)
                        if (behindMs / threadFrameMs > burst) {
                            val skip = (behindMs / threadFrameMs).toInt() - burst
                            repeat(skip.coerceAtMost(queue.size)) { queue.poll() }
                            skippedCatchUp += skip
                        }
                        nextSendAt = System.nanoTime()
                    }
                    var waited = 0L
                    var sent = false
                    while (running && !sent && waited < MAX_WAIT_MS) {
                        if (send(frame)) {
                            sent = true
                        } else {
                            try {
                                Thread.sleep(RETRY_MS)
                            } catch (_: InterruptedException) {
                                return@Thread
                            }
                            waited += RETRY_MS
                        }
                    }
                    if (!sent) {
                        val total = ++droppedLate
                        if (total == 1L || total % 50L == 0L) {
                            log("AUDIO: the car's window was full for ${waited}ms, dropped a frame (total $total)")
                        }
                    }
                    nextSendAt += tickNs
                }
            }, "audio-pacer").apply {
                isDaemon = true
                start()
            }
        return true
    }

    /** Hands a captured frame over. Never blocks: a full queue loses its oldest frame (the newest is the one to keep). */
    fun submit(frame: ByteArray) {
        if (!running) return
        if (!queue.offer(frame)) {
            queue.poll()
            queue.offer(frame)
            val total = ++droppedOverflow
            if (total == 1L || total % 50L == 0L) {
                log("AUDIO: the pacer queue overflowed (${capacity} frames), dropped the oldest (total $total)")
            }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        queue.clear()
        thread?.interrupt()
        thread = null
    }
}
