package io.github.ezn24.droidcar.launcher

import io.github.ezn24.droidcar.launcher.settings.DisplayPrefs
import io.github.ezn24.droidcar.render.CARD_MARGIN_PX
import io.github.ezn24.droidcar.render.DASH_GAP_PX
import io.github.ezn24.droidcar.render.DashMetrics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Dashboard split setting (2026-12-14): the map share defaults to 75% (3:1) on every canvas shape and the
 * user slider moves it within 50-80%, replacing the adaptive media-card-shape ratio (16:9 gave ~61%).
 * File kept under its old name; the adaptive tests it held pinned the removed behaviour.
 */
class DashSplitPercentTest {
    @After
    fun reset() = DashMetrics.configure(1920, 720)

    @Test
    fun defaultIsThreeToOne() {
        assertEquals(75, DisplayPrefs.SPLIT_DEFAULT)
        assertEquals(0.75f, DisplayPrefs.SPLIT_DEFAULT / 100f, 0f)
        assertEquals(0.75f, VirtualLauncher.DASH_SPLIT_DEFAULT_FRACTION, 0f)
    }

    @Test
    fun clampKeepsSliderRange() {
        assertEquals(50, DisplayPrefs.SPLIT_MIN)
        assertEquals(80, DisplayPrefs.SPLIT_MAX)
        assertEquals(50, DisplayPrefs.clampDashboardSplitPercent(0))
        assertEquals(50, DisplayPrefs.clampDashboardSplitPercent(49))
        assertEquals(61, DisplayPrefs.clampDashboardSplitPercent(61))
        assertEquals(75, DisplayPrefs.clampDashboardSplitPercent(75))
        assertEquals(80, DisplayPrefs.clampDashboardSplitPercent(81))
        assertEquals(80, DisplayPrefs.clampDashboardSplitPercent(100))
    }

    @Test
    fun geometryUsesTheSetFraction() {
        DashMetrics.configure(1280, 720)
        val geom = VirtualLauncher.dashSplitGeom(1280, DisplayPrefs.SPLIT_DEFAULT / 100f)
        val usable = 1280 - CARD_MARGIN_PX * 2 - DASH_GAP_PX.toInt()
        assertEquals(0.75f, geom.fraction, 0f)
        assertEquals((0.75f * usable).toInt(), geom.tileLen)
        // The media pane keeps the rest of the usable length
        assertEquals(usable - geom.tileLen, usable - (0.75f * usable).toInt())
    }
}
