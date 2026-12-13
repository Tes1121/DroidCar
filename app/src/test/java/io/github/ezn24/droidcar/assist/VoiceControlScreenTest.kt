package io.github.ezn24.droidcar.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceControlScreenTest {
    @Test
    fun statesFromRealSignalsOnly() {
        assertEquals(VoiceState.LISTENING, voiceState(micActive = true, overlayOnCar = false, enabled = true))
        assertEquals(VoiceState.ACTIVE, voiceState(micActive = false, overlayOnCar = true, enabled = true))
        assertEquals(VoiceState.HIDDEN, voiceState(micActive = false, overlayOnCar = false, enabled = true))
        assertEquals(VoiceState.HIDDEN, voiceState(micActive = true, overlayOnCar = true, enabled = false))
    }
}
