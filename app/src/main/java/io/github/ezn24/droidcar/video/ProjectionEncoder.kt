package io.github.ezn24.droidcar.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean

/**
 * H.264 Surface encoder for the non-CarPlay protocols (CarLife, ICCOA, Android Auto). Their head-unit decoders are
 * built for the vendors' phone apps: Baseline profile, Annex B start codes, SPS/PPS as codec config.
 * [constantBitrate] asks for CBR when the encoder supports it; [lowLatency] applies low-latency encoder hints and
 * QP floors; when [headroom] > 0, [onFrame] receives a buffer with [headroom] leading empty bytes and the encoded frame
 * starting at index [headroom] (payload length = `bytes.size - headroom`), avoiding a second frame copy.
 */
class ProjectionEncoder(
    private val width: Int,
    private val height: Int,
    @Volatile private var fps: Int,
    private val bitrate: Int,
    private val log: (String) -> Unit,
    private val onConfig: (ByteArray) -> Unit,
    private val onFrame: (ByteArray, key: Boolean, ptsUs: Long) -> Unit,
    private val constantBitrate: Boolean = false,
    private val iFrameIntervalSec: Int = 1,
    private val lowLatency: Boolean = true,
    private val repeatPreviousFrameUs: Long = DEFAULT_REPEAT_FRAME_US,
    private val headroom: Int = 0,
) {
    private var codec: MediaCodec? = null
    private val running = AtomicBoolean(false)

    private fun buildFormat(
        includeProfile: Boolean,
        includeLowLatency: Boolean,
        includeOptional: Boolean,
    ): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameIntervalSec)
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            if (includeProfile) setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            if (includeOptional) {
                if (constantBitrate) setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                // Static pictures produce no frames; repeat the last one only when asked (AA stays idle cleanly without it)
                if (repeatPreviousFrameUs > 0L) setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, repeatPreviousFrameUs)
            }
            if (includeLowLatency) {
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_LATENCY, 1)
                setInteger(MediaFormat.KEY_OPERATING_RATE, fps)
                setInteger(MediaFormat.KEY_VIDEO_QP_I_MIN, QP_I_MIN)
                setInteger(MediaFormat.KEY_VIDEO_QP_P_MIN, QP_P_MIN)
                setInteger(MediaFormat.KEY_VIDEO_QP_B_MIN, QP_P_MIN)
            }
        }

    fun start(): Surface? {
        val c =
            runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrElse {
                log("PROJECTION: no H.264 encoder: ${it.message}")
                return null
            }
        val surface =
            try {
                configureWithFallback(c)
                c.createInputSurface().also { c.start() }
            } catch (t: Throwable) {
                log("PROJECTION: encoder start failed: ${t.message}")
                runCatching { c.release() }
                return null
            }
        codec = c
        running.set(true)
        log("PROJECTION: encoder ${width}x$height@$fps ${bitrate / 1000} kbps (${c.name})")
        Thread({ drain(c) }, "projection-encoder").apply {
            isDaemon = true
            start()
        }
        return surface
    }

    private fun configureWithFallback(c: MediaCodec) {
        val plans =
            buildList {
                if (lowLatency) add(Triple(true, true, true))
                add(Triple(true, false, true))
                add(Triple(false, false, true))
                add(Triple(false, false, false))
            }
        var lastError: Throwable? = null
        for ((index, plan) in plans.withIndex()) {
            val (profile, ll, optional) = plan
            val fmt = buildFormat(profile, ll, optional)
            try {
                c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                if (index > 0) {
                    log("PROJECTION: encoder accepted fallback config #$index (profile=$profile lowLatency=$ll optional=$optional)")
                }
                return
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw lastError ?: IllegalStateException("encoder configure failed")
    }

    fun requestKeyFrame() {
        runCatching { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    fun setBitrate(bps: Int) {
        runCatching { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps) }) }
    }

    fun setFrameRate(next: Int) {
        fps = next
        runCatching { codec?.setParameters(Bundle().apply { putInt(MediaFormat.KEY_FRAME_RATE, next) }) }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        val c = codec ?: return
        codec = null
        runCatching { c.stop() }
        runCatching { c.release() }
    }

    private fun drain(c: MediaCodec) {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY) }
        val info = MediaCodec.BufferInfo()
        val lead = headroom.coerceAtLeast(0)
        try {
            while (running.get()) {
                val index = c.dequeueOutputBuffer(info, 100_000)
                if (index < 0) continue
                val buf = c.getOutputBuffer(index)
                if (buf != null && info.size > 0) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        val bytes = ByteArray(info.size)
                        buf.get(bytes)
                        onConfig(bytes)
                    } else {
                        val bytes = ByteArray(lead + info.size)
                        buf.get(bytes, lead, info.size)
                        onFrame(bytes, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, info.presentationTimeUs)
                    }
                }
                c.releaseOutputBuffer(index, false)
            }
        } catch (t: Throwable) {
            if (running.get()) log("PROJECTION: encoder drain ended: ${t.message}")
        }
    }

    companion object {
        const val DEFAULT_REPEAT_FRAME_US = 1_000_000L / 5
        private const val QP_I_MIN = 20
        private const val QP_P_MIN = 22

        /** Baidu's CarLife phone-app bitrates per stream width; head-unit decoders are tuned for them. */
        fun carLifeBitrateFor(streamWidth: Int): Int =
            when {
                streamWidth <= 768 -> 1_150_000
                streamWidth <= 848 -> 1_280_000
                streamWidth <= 1024 -> 1_920_000
                streamWidth <= 1280 -> 2_560_000
                else -> 3_840_000
            }
    }
}
