package io.github.ezn24.droidcar.audio

import android.content.Context
import io.github.ezn24.droidcar.call.CallState
import io.github.ezn24.droidcar.launcher.settings.DisplayPrefs

/**
 * Applies [AudioDuckPolicy] to the media gain while a session runs: polls the real call / assistant
 * signals twice a second and sets [AudioGain.duckQ15]; restore is automatic when they clear. Started
 * and stopped with the launcher session.
 */
object AudioDuckController {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var appContext: Context? = null
    private var lastDb = 0.0

    private val tick =
        object : Runnable {
            override fun run() {
                update()
                handler.postDelayed(this, 500L)
            }
        }

    @Synchronized
    fun start(context: Context) {
        appContext = context.applicationContext
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    @Synchronized
    fun stop() {
        handler.removeCallbacks(tick)
        appContext = null
        lastDb = 0.0
        AudioGain.duckQ15 = 32768
    }

    private fun update() {
        val ctx = appContext ?: return
        val db =
            AudioDuckPolicy.duckDb(
                callActive = CallState.current != null,
                // Assistant speech rides the same mixed capture as music on CarPlay, and the system
                // already ducks music under it before capture; ducking the whole mix here would also
                // lower the assistant's own voice. The policy's voice tier applies where a separated
                // channel exists. Call voice is separate (loopback), so the call duck is real.
                voiceActive = false,
                // CarPlay prompts ride the media stream and cannot be separated; Android Auto's
                // guidance channel already ducks through audio focus. No invented nav signal.
                navPromptActive = false,
                enabled = DisplayPrefs.audioDucking(ctx),
            )
        if (db == lastDb) return
        lastDb = db
        AudioGain.duckQ15 = AudioDuckPolicy.q15ForDb(db)
    }
}
