package io.github.ezn24.droidcar.audio

/**
 * Audio priority policy (CarPlay guide pp.27, 55-56): call > voice prompt / assistant > navigation
 * prompt > media. Returns how much the media stream is ducked, in dB (0 = no duck). Pure, unit-tested.
 *
 * Honest limits: on CarPlay everything rides the media stream, so a navigation prompt cannot be
 * separated from music there and [navPromptActive] is only fed where a separate guidance channel
 * exists (Android Auto already asks the car to duck via audio focus). Call and assistant signals are
 * real (CallState, assistant mic watch), so those ducks are applied to the captured PCM gain.
 */
object AudioDuckPolicy {
    const val CALL_DUCK_DB = -18.0
    const val VOICE_DUCK_DB = -12.0
    const val NAV_DUCK_DB = -8.0

    fun duckDb(
        callActive: Boolean,
        voiceActive: Boolean,
        navPromptActive: Boolean,
        enabled: Boolean,
    ): Double =
        when {
            !enabled -> 0.0
            callActive -> CALL_DUCK_DB
            voiceActive -> VOICE_DUCK_DB
            navPromptActive -> NAV_DUCK_DB
            else -> 0.0
        }

    /** Q15 multiplier for a duck in dB (0 dB = 32768 unity). */
    fun q15ForDb(db: Double): Int =
        if (db >= 0.0) 32768 else (32768.0 * Math.pow(10.0, db / 20.0)).toInt().coerceIn(0, 32768)
}
