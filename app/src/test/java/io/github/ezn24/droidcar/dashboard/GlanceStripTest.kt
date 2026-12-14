package io.github.ezn24.droidcar.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class GlanceStripTest {
    @Test
    fun liveActivityPriorityCallNavMediaClock() {
        assertEquals(GlanceKind.CALL, glanceKind(hasCall = true, hasNav = true, hasMedia = true))
        assertEquals(GlanceKind.NAV, glanceKind(hasCall = false, hasNav = true, hasMedia = true))
        assertEquals(GlanceKind.MEDIA, glanceKind(hasCall = false, hasNav = false, hasMedia = true))
        assertEquals(GlanceKind.CLOCK, glanceKind(hasCall = false, hasNav = false, hasMedia = false))
    }

    @Test
    fun distanceFormatting() {
        assertEquals("300 m", GlanceStripController.formatDistance(300))
        assertEquals("1.5 km", GlanceStripController.formatDistance(1500))
    }
}
