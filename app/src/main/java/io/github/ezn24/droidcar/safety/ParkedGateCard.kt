package io.github.ezn24.droidcar.safety

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import io.github.ezn24.droidcar.R
import io.github.ezn24.droidcar.launcher.VirtualLauncher
import io.github.ezn24.droidcar.render.OverlayCard
import io.github.ezn24.droidcar.ui.UiStrings
import io.github.ezn24.droidcar.ui.WallpaperStore
import io.github.ezn24.droidcar.util.Bg

/**
 * Glanceable "available when parked" card shown instead of launching a gated app while driving
 * (guide pp.5-8). It never tells the driver to pick up the phone; it auto-dismisses and needs no tap.
 * Rendered as a bitmap overlay like the notification banner, in the hint slot above banners.
 */
object ParkedGateCard {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile
    private var shown: OverlayCard? = null

    fun show(context: Context) {
        val app = context.applicationContext
        Bg.run("parked-gate-card") {
            val area = VirtualLauncher.appAreaRect() ?: return@run
            val scale = (minOf(VirtualLauncher.streamWidthPx, VirtualLauncher.streamHeightPx) / 540f).coerceIn(0.5f, 3f)
            val night = WallpaperStore.isNight(app)
            val title = UiStrings.text(R.string.parked_gate_title)
            val body = UiStrings.text(R.string.parked_gate_body)
            val bitmap = render(scale, area.width(), night, title, body)
            val left = area.left + (area.width() - bitmap.width) / 2f
            val top = area.top + 18f * scale
            val card =
                OverlayCard(
                    bitmap,
                    left,
                    top,
                    left + bitmap.width,
                    top + bitmap.height,
                    glassRadius = 20f * scale,
                    glassInset = 10f * scale,
                )
            shown = card
            VirtualLauncher.setOverlayCard(card)
            handler.postDelayed(
                {
                    if (shown === card) {
                        shown = null
                        VirtualLauncher.setOverlayCard(null)
                    }
                },
                3_500L,
            )
        }
    }

    internal fun render(
        scale: Float,
        maxWidth: Float,
        night: Boolean,
        title: String,
        body: String,
    ): Bitmap {
        val shadow = 10f * scale
        val cardW = minOf(maxWidth * 0.7f, 560f * scale)
        val cardH = 84f * scale
        val bitmap =
            Bitmap.createBitmap(
                (cardW + shadow * 2).toInt().coerceAtLeast(1),
                (cardH + shadow * 2).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val radius = 20f * scale
        val card = android.graphics.RectF(shadow, shadow, shadow + cardW, shadow + cardH)
        paint.color = 0xFF000000.toInt()
        paint.setShadowLayer(shadow * 0.8f, 0f, 2f * scale, 0x59000000)
        canvas.drawRoundRect(card, radius, radius, paint)
        paint.clearShadowLayer()
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        canvas.drawRoundRect(card, radius, radius, paint)
        paint.xfermode = null
        paint.color = if (night) 0x9E2C2C2E.toInt() else 0xB8F2F2F7.toInt()
        canvas.drawRoundRect(card, radius, radius, paint)

        val primary = if (night) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val secondary = if (night) 0xFFD1D1D6.toInt() else 0xFF3C3C43.toInt()
        val pad = 18f * scale

        fun line(
            value: String,
            size: Float,
            y: Float,
            color: Int,
            bold: Boolean,
        ) {
            paint.textSize = size * scale
            paint.typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            paint.color = color
            val clipped =
                TextUtils
                    .ellipsize(value.replace('\n', ' '), paint, (cardW - pad * 2).coerceAtLeast(1f), TextUtils.TruncateAt.END)
                    .toString()
            canvas.drawText(clipped, card.left + pad, card.top + y * scale, paint)
        }
        line(title, 18f, 34f, primary, true)
        line(body, 15f, 60f, secondary, false)
        return bitmap
    }
}
