package io.github.ezn24.droidcar.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDuckPolicyTest {
    @Test
    fun priorityCallVoiceNavMedia() {
        assertEquals(AudioDuckPolicy.CALL_DUCK_DB, AudioDuckPolicy.duckDb(true, true, true, true), 0.0)
        assertEquals(AudioDuckPolicy.VOICE_DUCK_DB, AudioDuckPolicy.duckDb(false, true, true, true), 0.0)
        assertEquals(AudioDuckPolicy.NAV_DUCK_DB, AudioDuckPolicy.duckDb(false, false, true, true), 0.0)
        assertEquals(0.0, AudioDuckPolicy.duckDb(false, false, false, true), 0.0)
        assertEquals(0.0, AudioDuckPolicy.duckDb(true, true, true, false), 0.0)
    }

    @Test
    fun q15Conversion() {
        assertEquals(32768, AudioDuckPolicy.q15ForDb(0.0))
        assertTrue(AudioDuckPolicy.q15ForDb(-12.0) in 8000..8500)
        assertTrue(AudioDuckPolicy.q15ForDb(-18.0) < AudioDuckPolicy.q15ForDb(-12.0))
    }
}
