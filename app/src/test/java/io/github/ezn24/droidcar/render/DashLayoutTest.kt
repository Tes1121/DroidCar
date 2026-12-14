package io.github.ezn24.droidcar.render

import io.github.ezn24.droidcar.launcher.VirtualLauncher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dashboard layout (side by side / Dock at bottom / portrait), 2026-11-17. */
class DashLayoutTest {
    @After
    fun reset() = DashMetrics.configure(1920, 720)

    @Test
    fun tallWideCanvasReservesSpaceForTheSideDockOnEitherSide() {
        assertTrue(DashLayout.usesDedicatedSideDock(1920, 880))
        assertFalse(DashLayout.usesDedicatedSideDock(1920, 720))

        val scale = DashLayout.dockScale(1920, 880, 85, atBottom = false)
        val dockWidth = (48 * (684 / 160f) * scale).toInt()
        assertEquals(143, dockWidth)
        for (onRight in listOf(false, true)) {
            val layout = DashLayout.resolve(DashLayout.PREF_DOCK_BOTTOM, 1920, 880, onRight)
            assertFalse(layout.dockAtBottom)
            assertEquals(onRight, layout.dockOnRight)
            assertEquals(1777, appAreaRight(1920, dockWidth, onRight) - appAreaLeft(dockWidth, onRight))
        }
    }

    @Test
    fun wideScreensIgnoreThePreference() {
        for (pref in listOf(DashLayout.PREF_SIDE, DashLayout.PREF_MUSIC_BOTTOM, DashLayout.PREF_DOCK_BOTTOM, DashLayout.PREF_AUTO)) {
            assertEquals(pref, DashLayout.SIDE_BY_SIDE, DashLayout.resolve(pref, 1920, 720))
            assertEquals(pref, DashLayout.SIDE_BY_SIDE, DashLayout.resolve(pref, 1280, 488))
        }
    }

    @Test
    fun narrowScreensFollowThePreferenceDefaultingToDockBottom() {
        assertEquals(DashLayout.SIDE_BY_SIDE, DashLayout.resolve(DashLayout.PREF_SIDE, 800, 480))
        assertEquals(DashLayout.DOCK_BOTTOM, DashLayout.resolve(DashLayout.PREF_AUTO, 800, 480)) // Old "auto" value
        // The removed old "music at bottom" value is treated as the default (Dock at bottom)
        assertEquals(DashLayout.DOCK_BOTTOM, DashLayout.resolve(DashLayout.PREF_MUSIC_BOTTOM, 960, 540))
        assertEquals(DashLayout.DOCK_BOTTOM, DashLayout.resolve(DashLayout.PREF_DOCK_BOTTOM, 1280, 720))
        // Portrait head units are unaffected by the preference
        assertEquals(DashLayout.PORTRAIT, DashLayout.resolve(DashLayout.PREF_DOCK_BOTTOM, 1080, 1920))
        assertEquals(DashLayout.PORTRAIT, DashLayout.resolve("garbage", 720, 1280))
    }

    @Test
    fun layoutFlagsAreIndependent() {
        assertEquals(true to false, DashLayout.DOCK_BOTTOM.dockAtBottom to DashLayout.DOCK_BOTTOM.splitVertical)
        assertEquals(true to true, DashLayout.PORTRAIT.dockAtBottom to DashLayout.PORTRAIT.splitVertical)
    }

    /** Portrait head unit (dock at bottom, dockWidth passed as 0): geometry keeps the old behavior. */
    @Test
    fun portraitGeometryUnchanged() {
        DashMetrics.configure(1080, 1920)
        val media = mediaPaneBounds(1080, 1500, 0, 1000f, portrait = true)
        assertEquals(CARD_MARGIN_PX.toFloat(), media.left, 0f)
    }

    @Test
    fun cfMotoVisibleCanvasKeepsControlsAndMapAboveDock() {
        // FA85 reports 800 x 1280 with the top 224 px covered by instruments.
        val width = 800
        val height = 1056
        DashMetrics.configure(width, height)
        val layout = DashLayout.resolve(DashLayout.PREF_SIDE, width, height)
        assertEquals(DashLayout.PORTRAIT, layout)
        val scale = DashLayout.dockScale(width, height, 100, layout.dockAtBottom)
        val dock = (VirtualLauncher.DOCK_WIDTH_DP * (420f * width / 540f) / 160f * scale).toInt()
        val appH = height - dock
        val fraction = VirtualLauncher.DASH_SPLIT_DEFAULT_FRACTION
        assertEquals(0.75f, fraction, 0f)
        val split = VirtualLauncher.dashSplitGeom(appH, fraction).splitCenter
        for (swapped in listOf(false, true)) {
            val media = mediaPaneBounds(width, appH, 0, split, portrait = true, swapped = swapped)
            val map = mapPaneBounds(width, appH, 0, split, portrait = true, swapped = swapped)
            assertTrue(media.height in 210..225)
            assertTrue(media.bottom <= appH && map.bottom <= appH)
            assertTrue(if (swapped) media.bottom < map.top else map.bottom < media.top)
            val y = (media.top + media.bottom) / 2f
            assertTrue(media.contains(400f, y) && !map.contains(400f, y))
        }
    }

    /** Landscape with Dock at bottom: side by side, cards start at x = margin and end at the app area (above the dock). */
    @Test
    fun dockBottomLandscapeSideBySide() {
        DashMetrics.configure(800, 480)
        val appH = 480 - 80
        val f = VirtualLauncher.DASH_SPLIT_DEFAULT_FRACTION
        val geom = VirtualLauncher.dashSplitGeom(800, f)
        val media = mediaPaneBounds(800, appH, 0, geom.splitCenter, portrait = false)
        val map = mapPaneBounds(800, appH, 0, geom.splitCenter, portrait = false, swapped = false)
        assertEquals(CARD_MARGIN_PX.toFloat(), map.left, 0f)
        assertTrue(map.right < media.left)
        assertEquals(appH - CARD_MARGIN_PX.toFloat(), media.bottom, 0f)
    }

    /** Right-hand drive: side dock on the right on wide and narrow side-by-side; bottom/portrait unaffected. */
    @Test
    fun dockOnRightResolution() {
        assertEquals(DashLayout.SIDE_BY_SIDE_RIGHT, DashLayout.resolve(DashLayout.PREF_DOCK_BOTTOM, 1920, 720, dockOnRight = true))
        assertEquals(DashLayout.SIDE_BY_SIDE_RIGHT, DashLayout.resolve(DashLayout.PREF_SIDE, 1280, 720, dockOnRight = true))
        assertEquals(DashLayout.DOCK_BOTTOM, DashLayout.resolve(DashLayout.PREF_DOCK_BOTTOM, 1280, 720, dockOnRight = true))
        assertEquals(DashLayout.PORTRAIT, DashLayout.resolve(DashLayout.PREF_SIDE, 720, 1280, dockOnRight = true))
        assertTrue(DashLayout.SIDE_BY_SIDE_RIGHT.dockOnRight && !DashLayout.SIDE_BY_SIDE_RIGHT.dockAtBottom)
    }

    /** Right dock geometry: panes partition the app area left of the dock, never under it. */
    @Test
    fun rightDockPaneGeometry() {
        DashMetrics.configure(1920, 720)
        val dockW = 168
        val appW = 1920 - dockW
        val geom = VirtualLauncher.dashSplitGeom(appW, 0.75f)
        for (swapped in listOf(false, true)) {
            val media = mediaPaneBounds(1920, 720, dockW, geom.splitCenter, portrait = false, swapped = swapped, dockOnRight = true)
            val map = mapPaneBounds(1920, 720, dockW, geom.splitCenter, portrait = false, swapped = swapped, dockOnRight = true)
            assertEquals(CARD_MARGIN_PX.toFloat(), minOf(map.left, media.left), 0f)
            assertEquals(appW - CARD_MARGIN_PX.toFloat(), maxOf(map.right, media.right), 0f)
            assertTrue(map.right <= media.left || media.right <= map.left)
            assertTrue(map.width > media.width)
        }
        assertEquals(0, appAreaLeft(dockW, dockOnRight = true))
        assertEquals(appW, appAreaRight(1920, dockW, dockOnRight = true))
        assertEquals(dockW, appAreaLeft(dockW, dockOnRight = false))
        assertEquals(1920, appAreaRight(1920, dockW, dockOnRight = false))
    }

    @Test
    fun dockSideDefaultFollowsLocale() {
        val prefs = io.github.ezn24.droidcar.launcher.settings.DisplayPrefs
        assertTrue(prefs.resolveDockOnRight(null, "th", "TH"))
        assertTrue(prefs.resolveDockOnRight(null, "en", "TH"))
        assertTrue(!prefs.resolveDockOnRight(null, "en", "US"))
        assertTrue(prefs.resolveDockOnRight("right", "en", "US"))
        assertTrue(!prefs.resolveDockOnRight("left", "th", "TH"))
    }
}
