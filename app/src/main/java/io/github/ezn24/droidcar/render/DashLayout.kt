package io.github.ezn24.droidcar.render

/**
 * Dashboard layout (2026-11-17). "Where the dock is" and "how map/media are split" used to be expressed by the single
 * `dockAtBottom` (portrait head unit = dock at bottom + top/bottom split); narrow screens need the two combined independently:
 *
 * | Layout            | dock   | split              | Use                                   |
 * |-------------------|--------|--------------------|---------------------------------------|
 * | SIDE_BY_SIDE      | left   | map left, media right | wide (1920x720, 1280x488)          |
 * | SIDE_BY_SIDE_RIGHT| right  | map left, media right | right-hand-drive cars (guide p.37) |
 * | DOCK_BOTTOM       | bottom | map left, media right | narrow landscape, Android Auto style |
 * | PORTRAIT          | bottom | map top, media bottom | portrait head unit (preference ignored) |
 *
 * The dock side is a per-car setting (`DisplayPrefs.dockOnRight`); it only moves a side dock. A bottom
 * dock (narrow default, portrait) is unaffected, so on a narrow car the side choice takes effect when
 * the layout is side-by-side.
 */
enum class DashLayout(
    val dockAtBottom: Boolean,
    val splitVertical: Boolean,
    val dockOnRight: Boolean = false,
) {
    SIDE_BY_SIDE(dockAtBottom = false, splitVertical = false),
    SIDE_BY_SIDE_RIGHT(dockAtBottom = false, splitVertical = false, dockOnRight = true),
    DOCK_BOTTOM(dockAtBottom = true, splitVertical = false),
    PORTRAIT(dockAtBottom = true, splitVertical = true),
    ;

    companion object {
        /** Legacy "auto" value: merged into the default (dock at bottom on narrow screens); treated as [PREF_DOCK_BOTTOM] when read. */
        const val PREF_AUTO = "auto"
        const val PREF_SIDE = "side"

        /**
         * Removed "music at bottom" layout (2026-11-17, the user settled on dock at bottom after trying it); treated as
         * the default when read.
         */
        const val PREF_MUSIC_BOTTOM = "music_bottom"
        const val PREF_DOCK_BOTTOM = "dock_bottom"

        /**
         * Narrow-screen criterion: only below this canvas aspect ratio is the preference consulted. 8:3 (1920x720 = 2.67, 1280x488 = 2.62)
         * is always side-by-side; 16:9 (1.78) and 800x480 (1.67) follow the layout the user picked in settings.
         */
        const val NARROW_ASPECT = 1.9f

        /** The 1920×880 head unit uses a dedicated side rail and app-only display bounds, including for the IME. */
        fun usesDedicatedSideDock(width: Int, height: Int): Boolean = width == 1920 && height == 880

        fun dockScale(width: Int, height: Int, widthPercent: Int, atBottom: Boolean): Float {
            val shapeScale =
                when {
                    atBottom -> 0.72f
                    usesDedicatedSideDock(width, height) -> 0.82f
                    else -> 1f
                }
            return widthPercent / 100f * shapeScale
        }

        fun isNarrow(
            canvasWidth: Int,
            canvasHeight: Int,
        ): Boolean = canvasWidth.toFloat() / canvasHeight.coerceAtLeast(1) < NARROW_ASPECT

        /**
         * Resolves this session's layout from the preference and canvas (pure function, pinned by unit tests). The
         * preference **applies only to narrow landscape**
         * (2026-11-17 user request: wide screens keep the default); a portrait head unit is always [PORTRAIT];
         * narrow screens default to dock at bottom,
         * and only an explicit "side by side" choice splits left/right. [dockOnRight] applies to every
         * side-dock result, wide screens included (right-hand-drive cars are wide too).
         */
        fun resolve(
            pref: String,
            canvasWidth: Int,
            canvasHeight: Int,
            dockOnRight: Boolean = false,
        ): DashLayout {
            if (canvasHeight > canvasWidth) return PORTRAIT
            val side = if (dockOnRight) SIDE_BY_SIDE_RIGHT else SIDE_BY_SIDE
            if (!isNarrow(canvasWidth, canvasHeight)) return side
            return when (pref) {
                PREF_SIDE -> side
                else -> DOCK_BOTTOM
            }
        }
    }
}
