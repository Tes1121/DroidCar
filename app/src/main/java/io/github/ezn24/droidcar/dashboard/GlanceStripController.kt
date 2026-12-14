package io.github.ezn24.droidcar.dashboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import io.github.ezn24.droidcar.R
import io.github.ezn24.droidcar.call.CallState
import io.github.ezn24.droidcar.launcher.VirtualLauncher
import io.github.ezn24.droidcar.launcher.settings.DisplayPrefs
import io.github.ezn24.droidcar.media.MediaSessionsState
import io.github.ezn24.droidcar.nav.CarRouteGuidance
import io.github.ezn24.droidcar.nav.NavInfo
import io.github.ezn24.droidcar.render.OverlayCard
import io.github.ezn24.droidcar.ui.UiStrings
import io.github.ezn24.droidcar.ui.WallpaperStore
import io.github.ezn24.droidcar.util.Bg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Live-activity priority for the glance strip (guide pp.37-42): call, then navigation, then media. */
enum class GlanceKind { CALL, NAV, MEDIA, CLOCK }

fun glanceKind(
    hasCall: Boolean,
    hasNav: Boolean,
    hasMedia: Boolean,
): GlanceKind =
    when {
        hasCall -> GlanceKind.CALL
        hasNav -> GlanceKind.NAV
        hasMedia -> GlanceKind.MEDIA
        else -> GlanceKind.CLOCK
    }

/**
 * Glanceable widget strip + Live-Activities-like card on the dashboard (guide pp.37-42), drawn as one
 * pill overlay above the dashboard cards and below banners/dock. Left: clock + date (the dock already
 * shows the clock; the date is new). Right: the highest-priority live activity from data the app
 * already has — active call, navigation ETA / next maneuver, or now playing. There is no weather or
 * calendar source in the app, so none is invented. One tap opens the relevant surface; nothing here
 * needs a second tap or the phone.
 */
object GlanceStripController {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var appContext: Context? = null
    @Volatile
    private var navInfo: NavInfo? = null
    @Volatile
    private var card: OverlayCard? = null
    @Volatile
    private var kind: GlanceKind = GlanceKind.CLOCK
    private var held = false
    private var lastText = ""

    private val tick =
        object : Runnable {
            override fun run() {
                refresh()
                handler.postDelayed(this, 5_000L)
            }
        }
    private val refreshListener: () -> Unit = { refresh() }

    @Synchronized
    fun start(context: Context) {
        appContext = context.applicationContext
        CarRouteGuidance.listen("glance-strip") { info ->
            navInfo = info
            refresh()
        }
        CallState.addListener(refreshListener)
        MediaSessionsState.addListener(refreshListener)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    @Synchronized
    fun stop() {
        CarRouteGuidance.unlisten("glance-strip")
        CallState.removeListener(refreshListener)
        MediaSessionsState.removeListener(refreshListener)
        handler.removeCallbacks(tick)
        navInfo = null
        card = null
        lastText = ""
        VirtualLauncher.setGlanceCard(null)
    }

    fun refresh() {
        val ctx = appContext ?: return
        Bg.run("glance-strip") { render(ctx) }
    }

    /** One-tap actions; returns true when the touch belongs to the strip. */
    fun onContact(
        down: Boolean,
        x: Float,
        y: Float,
    ): Boolean {
        val current = card ?: return false
        if (!down) {
            val was = held
            held = false
            return was
        }
        if (x < current.left || x >= current.right || y < current.top || y >= current.bottom) return false
        held = true
        val ctx = appContext ?: return true
        when (kind) {
            GlanceKind.CALL -> Bg.run("glance-call") { VirtualLauncher.showDashboardForCall() }
            GlanceKind.NAV -> Bg.run("glance-nav") { if (!VirtualLauncher.mapFullscreen) VirtualLauncher.toggleMapFullscreen() }
            GlanceKind.MEDIA -> {
                val pkg = MediaSessionsState.nowPlaying?.pkg
                val component = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it)?.component }
                if (component != null) Bg.run("glance-media") { VirtualLauncher.launchMediaApp(component) }
            }
            GlanceKind.CLOCK -> Unit
        }
        return true
    }

    private fun render(ctx: Context) {
        val visible =
            DisplayPrefs.glanceStrip(ctx) &&
                VirtualLauncher.dashboardMode &&
                !VirtualLauncher.mapFullscreen &&
                !VirtualLauncher.assistCoversDashboard
        if (!visible) {
            if (card != null) {
                card = null
                lastText = ""
                VirtualLauncher.setGlanceCard(null)
            }
            return
        }
        val area = VirtualLauncher.appAreaRect() ?: return
        val call = CallState.current
        val nav = navInfo?.takeIf { it.instruction.isNotBlank() || it.etaEpochSeconds != null || it.toManeuver != null }
        val media = MediaSessionsState.nowPlaying?.takeIf { !it.title.isNullOrBlank() }
        kind = glanceKind(call != null, nav != null, media != null)
        val now = Date()
        val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        val date = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(now)
        val live =
            when (kind) {
                GlanceKind.CALL ->
                    listOfNotNull(
                        UiStrings.text(
                            if (call?.phase == CallState.Phase.RINGING) R.string.glance_call_ringing else R.string.glance_call_active,
                        ),
                        call?.caller?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                GlanceKind.NAV -> navText(nav!!)
                GlanceKind.MEDIA -> listOfNotNull(media!!.title, media.artist).joinToString(" — ")
                GlanceKind.CLOCK -> UiStrings.text(R.string.glance_ready)
            }
        val textKey = "$clock|$date|$kind|$live|${area.width()}x${area.height()}"
        if (textKey == lastText && card != null) return
        lastText = textKey
        val scale = (minOf(VirtualLauncher.streamWidthPx, VirtualLauncher.streamHeightPx) / 540f).coerceIn(0.5f, 3f)
        val bitmap = renderPill(scale, area.width(), WallpaperStore.isNight(ctx), "$clock  $date", live)
        val left = area.left + (area.width() - bitmap.width) / 2f
        val top = area.bottom - bitmap.height - 14f * scale
        val next =
            OverlayCard(bitmap, left, top, left + bitmap.width, top + bitmap.height, glassRadius = 26f * scale, glassInset = 8f * scale)
        card = next
        VirtualLauncher.setGlanceCard(next)
    }

    private fun navText(nav: NavInfo): String {
        val parts = mutableListOf<String>()
        nav.toManeuver?.let { parts += formatDistance(it.meters) }
        if (nav.instruction.isNotBlank()) parts += nav.instruction
        nav.etaEpochSeconds?.let { eta ->
            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(eta * 1000L))
            parts += UiStrings.format(R.string.glance_eta, time)
        }
        return parts.joinToString(" · ").ifBlank { UiStrings.text(R.string.glance_navigating) }
    }

    internal fun formatDistance(meters: Long): String =
        if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000f) else "$meters m"

    private fun renderPill(
        scale: Float,
        maxWidth: Float,
        night: Boolean,
        leftText: String,
        rightText: String,
    ): Bitmap {
        val shadow = 8f * scale
        val cardW = minOf(maxWidth * 0.92f, 860f * scale)
        val cardH = 52f * scale
        val bitmap =
            Bitmap.createBitmap(
                (cardW + shadow * 2).toInt().coerceAtLeast(1),
                (cardH + shadow * 2).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val radius = cardH / 2f
        val rect = android.graphics.RectF(shadow, shadow, shadow + cardW, shadow + cardH)
        paint.color = 0xFF000000.toInt()
        paint.setShadowLayer(shadow * 0.8f, 0f, 2f * scale, 0x59000000)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.clearShadowLayer()
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.xfermode = null
        paint.color = if (night) 0x9E2C2C2E.toInt() else 0xB8F2F2F7.toInt()
        canvas.drawRoundRect(rect, radius, radius, paint)

        val primary = if (night) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val secondary = if (night) 0xFFD1D1D6.toInt() else 0xFF3C3C43.toInt()
        val pad = 20f * scale
        val baseline = rect.centerY() + 6f * scale
        paint.textSize = 17f * scale
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        paint.color = primary
        canvas.drawText(leftText, rect.left + pad, baseline, paint)
        val leftWidth = paint.measureText(leftText)
        paint.textSize = 16f * scale
        paint.typeface = android.graphics.Typeface.DEFAULT
        paint.color = secondary
        val available = (cardW - pad * 2 - leftWidth - 18f * scale).coerceAtLeast(1f)
        val clipped = TextUtils.ellipsize(rightText.replace('\n', ' '), paint, available, TextUtils.TruncateAt.END).toString()
        canvas.drawText(clipped, rect.left + pad + leftWidth + 18f * scale, baseline, paint)
        return bitmap
    }
}
