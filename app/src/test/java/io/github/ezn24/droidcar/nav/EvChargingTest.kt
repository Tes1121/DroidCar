package io.github.ezn24.droidcar.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvChargingTest {
    @Test
    fun queryIncludesPreferredNetwork() {
        assertEquals("EV charging station", EvCharging.query(""))
        assertEquals("EV charging station PTT EV Station PluZ", EvCharging.query(" PTT EV Station PluZ "))
        assertTrue(EvCharging.geoUri("EV charging station").startsWith("geo:0,0?q=EV"))
    }
}
