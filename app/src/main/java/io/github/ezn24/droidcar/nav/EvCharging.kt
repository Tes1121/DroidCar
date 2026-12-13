package io.github.ezn24.droidcar.nav

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.ezn24.droidcar.launcher.VirtualLauncher
import io.github.ezn24.droidcar.launcher.settings.DisplayPrefs
import io.github.ezn24.droidcar.shizuku.Shell
import io.github.ezn24.droidcar.util.Bg

/**
 * EV charging POI entry (CarPlay guide pp.59-60, charging apps): opens the user's chosen map app with a
 * real geo: search for charging stations near the current position / route. No station data is invented
 * or cached; the map app owns results, availability and routing. Preferred app and network come from
 * settings; without a preferred app the system geo: resolver (usually the default map) handles it.
 */
object EvCharging {
    /** Pure search query, pinned by unit tests. */
    fun query(network: String): String =
        listOf("EV charging station", network.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    /** Pure geo: search URI for [query]. */
    fun geoUri(query: String): String = "geo:0,0?q=" + java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")

    /**
     * Opens the charging search on the car map display when a session is attached, else on the phone.
     * Background thread only (shell launch on the car display).
     */
    fun open(context: Context) {
        val app = context.applicationContext
        val uri = geoUri(query(DisplayPrefs.evChargingNetwork(app)))
        val preferred = DisplayPrefs.evChargingApp(app)
        Bg.run("ev-charging") {
            val displayId = VirtualLauncher.mapDisplayId
            if (displayId >= 0) {
                val pkgArg = if (preferred.isNotBlank()) " -p ${preferred.asShellArgument()}" else ""
                val result =
                    Shell.exec(
                        "am start -a android.intent.action.VIEW -d ${uri.asShellArgument()}$pkgArg --display $displayId",
                        timeoutMs = 8000,
                    )
                VirtualLauncher.logSink?.invoke("EV: charging search -> map display ok=${result.ok}")
                if (result.ok) {
                    if (!VirtualLauncher.mapFullscreen) VirtualLauncher.toggleMapFullscreen()
                    return@run
                }
            }
            val intent =
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (preferred.isNotBlank()) setPackage(preferred)
                }
            runCatching { app.startActivity(intent) }
                .onFailure {
                    // Preferred app cannot handle geo: search; fall back to the system resolver.
                    runCatching {
                        app.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
        }
    }

    private fun String.asShellArgument(): String = "'" + replace("'", "'\\''") + "'"
}
