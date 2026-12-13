package io.github.ezn24.droidcar.assist

import android.content.Context
import io.github.ezn24.droidcar.R
import io.github.ezn24.droidcar.launcher.VirtualLauncher
import io.github.ezn24.droidcar.launcher.settings.DisplayPrefs
import io.github.ezn24.droidcar.render.OverlayCard
import io.github.ezn24.droidcar.safety.ParkedGateCard
import io.github.ezn24.droidcar.ui.UiStrings
import io.github.ezn24.droidcar.ui.WallpaperStore
import io.github.ezn24.droidcar.util.Bg

/** Voice-control states the existing assist integration can actually know (guide p.27). */
enum class VoiceState { HIDDEN, LISTENING, ACTIVE }

/** Pure state decision, pinned by unit tests. Thinking vs speaking cannot be told apart, so both are ACTIVE. */
fun voiceState(
    micActive: Boolean,
    overlayOnCar: Boolean,
    enabled: Boolean,
): VoiceState =
    when {
        !enabled -> VoiceState.HIDDEN
        micActive -> VoiceState.LISTENING
        overlayOnCar -> VoiceState.ACTIVE
        else -> VoiceState.HIDDEN
    }

/**
 * Voice-control status screen on the car while the assistant is active (guide p.27: display the voice
 * control screen while a voice-based service is active). A glanceable card at the top of the app area;
 * it needs no tap and disappears when the assistant does. The assistant's own overlay still draws
 * above it when present.
 */
object VoiceControlScreen {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var appContext: Context? = null
    private var shownState = VoiceState.HIDDEN
    @Volatile
    private var shownCard: OverlayCard? = null

    private val tick =
        object : Runnable {
            override fun run() {
                update()
                handler.postDelayed(this, 400L)
            }
        }

    @Synchronized
    fun start(context: Context) {
        appContext = context.applicationContext
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    @Synchronized
    fun stop() {
        handler.removeCallbacks(tick)
        appContext = null
        hide()
    }

    private fun hide() {
        if (shownCard != null) {
            shownCard = null
            shownState = VoiceState.HIDDEN
            VirtualLauncher.setOverlayCard(null)
        }
    }

    private fun update() {
        val ctx = appContext ?: return
        val state =
            voiceState(
                micActive = AssistOverlayController.isMicActive(),
                overlayOnCar = AssistOverlayController.isOnCar(),
                enabled = DisplayPrefs.voiceControlScreen(ctx),
            )
        if (state == shownState) return
        shownState = state
        if (state == VoiceState.HIDDEN) {
            hide()
            return
        }
        Bg.run("voice-control-screen") {
            val area = VirtualLauncher.appAreaRect() ?: return@run
            val scale = (minOf(VirtualLauncher.streamWidthPx, VirtualLauncher.streamHeightPx) / 540f).coerceIn(0.5f, 3f)
            val title =
                UiStrings.text(
                    if (state == VoiceState.LISTENING) R.string.voice_listening else R.string.voice_active,
                )
            val body = UiStrings.text(R.string.voice_hint)
            val bitmap = ParkedGateCard.render(scale, area.width(), WallpaperStore.isNight(ctx), title, body)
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
            shownCard = card
            VirtualLauncher.setOverlayCard(card)
        }
    }
}
