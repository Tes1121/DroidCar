package io.github.ezn24.droidcar.render

/** Single source of stream-pixel coordinates: display creation, composition and touch use the same integer bounds. */
data class PaneBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Int get() = (right - left).toInt().coerceAtLeast(1)
    val height: Int get() = (bottom - top).toInt().coerceAtLeast(1)

    fun contains(
        x: Float,
        y: Float,
    ): Boolean = x >= left && x < right && y >= top && y < bottom
}

/**
 * App-area horizontal extent in stream pixels for a side dock of [dockWidth]: left dock leaves the area
 * right of the dock, right dock (right-hand drive) leaves it left of the dock. A bottom dock passes
 * dockWidth = 0, so both forms agree.
 */
fun appAreaLeft(
    dockWidth: Int,
    dockOnRight: Boolean,
): Int = if (dockOnRight) 0 else dockWidth

fun appAreaRight(
    streamWidth: Int,
    dockWidth: Int,
    dockOnRight: Boolean,
): Int = if (dockOnRight) streamWidth - dockWidth else streamWidth

fun mediaPaneBounds(
    streamWidth: Int,
    appHeight: Int,
    dockWidth: Int,
    splitCenter: Float,
    portrait: Boolean,
    swapped: Boolean = false,
    dockOnRight: Boolean = false,
): PaneBounds {
    val start = (splitCenter + DASH_GAP_PX / 2f).toInt().toFloat()
    val margin = CARD_MARGIN_PX.toFloat()
    val areaLeft = appAreaLeft(dockWidth, dockOnRight).toFloat()
    val areaRight = appAreaRight(streamWidth, dockWidth, dockOnRight).toFloat()
    if (swapped) {
        val regular = mediaPaneBounds(streamWidth, appHeight, dockWidth, splitCenter, portrait, false, dockOnRight)
        return if (portrait) {
            PaneBounds(areaLeft + margin, margin, areaRight - margin, margin + regular.height)
        } else {
            PaneBounds(areaLeft + margin, margin, areaLeft + margin + regular.width, appHeight - margin)
        }
    }
    // portrait = top/bottom split; with a side dock x starts at the app area's left edge;
    // with the dock at the bottom dockWidth=0
    return if (portrait) {
        PaneBounds(areaLeft + margin, start, areaRight - margin, appHeight - margin)
    } else {
        PaneBounds(start.coerceAtLeast(areaLeft + margin), margin, areaRight - margin, appHeight - margin)
    }
}

fun mapPaneBounds(
    streamWidth: Int,
    appHeight: Int,
    dockWidth: Int,
    splitCenter: Float,
    portrait: Boolean,
    swapped: Boolean,
    dockOnRight: Boolean = false,
): PaneBounds {
    val margin = CARD_MARGIN_PX.toFloat()
    val areaLeft = appAreaLeft(dockWidth, dockOnRight).toFloat()
    val areaRight = appAreaRight(streamWidth, dockWidth, dockOnRight).toFloat()
    val media = mediaPaneBounds(streamWidth, appHeight, dockWidth, splitCenter, portrait, swapped, dockOnRight)
    return if (portrait) {
        if (swapped) {
            PaneBounds(areaLeft + margin, media.bottom + DASH_GAP_PX, areaRight - margin, appHeight - margin)
        } else {
            PaneBounds(areaLeft + margin, margin, areaRight - margin, media.top - DASH_GAP_PX)
        }
    } else {
        if (swapped) {
            PaneBounds(media.right + DASH_GAP_PX, margin, areaRight - margin, appHeight - margin)
        } else {
            PaneBounds(areaLeft + margin, margin, media.left - DASH_GAP_PX, appHeight - margin)
        }
    }
}
