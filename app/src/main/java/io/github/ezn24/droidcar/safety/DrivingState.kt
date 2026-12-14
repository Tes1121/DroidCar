package io.github.ezn24.droidcar.safety

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.ezn24.droidcar.launcher.settings.DisplayPrefs

/**
 * Driving-restriction state for the CarPlay guide phase 1 (guide pp.5-8, 51): the head unit does not report
 * whether the car is moving, so the phone's GPS speed is the signal. Enter driving at >= [ENTER_KMH], leave
 * only after staying below [EXIT_KMH] for [EXIT_HOLD_MS] (traffic-light stops must not unlock the launcher),
 * and a fix older than [STALE_MS] counts as parked (tunnels must not lock the user out forever; the gate is
 * a safety aid, not an interlock). Pure hysteresis is pinned by unit tests; the monitor only feeds it.
 */
class DrivingHysteresis(
    private val enterKmh: Float = ENTER_KMH,
    private val exitKmh: Float = EXIT_KMH,
    private val exitHoldMs: Long = EXIT_HOLD_MS,
    private val staleMs: Long = STALE_MS,
) {
    var driving: Boolean = false
        private set

    private var lastFixMs: Long = -1L
    private var belowExitSinceMs: Long = -1L

    /** Feeds one speed sample; returns the (possibly unchanged) driving state. */
    fun update(
        speedKmh: Float?,
        nowMs: Long,
    ): Boolean {
        if (speedKmh == null) return tick(nowMs)
        lastFixMs = nowMs
        when {
            speedKmh >= enterKmh -> {
                driving = true
                belowExitSinceMs = -1L
            }
            speedKmh < exitKmh -> {
                if (belowExitSinceMs < 0L) belowExitSinceMs = nowMs
                if (nowMs - belowExitSinceMs >= exitHoldMs) driving = false
            }
            else -> belowExitSinceMs = -1L
        }
        return driving
    }

    /** Ages the state without a new fix; a stale fix releases the restriction. */
    fun tick(nowMs: Long): Boolean {
        if (driving && lastFixMs >= 0L && nowMs - lastFixMs > staleMs) {
            driving = false
            belowExitSinceMs = -1L
        }
        return driving
    }

    fun reset() {
        driving = false
        lastFixMs = -1L
        belowExitSinceMs = -1L
    }

    companion object {
        const val ENTER_KMH = 8f
        const val EXIT_KMH = 3f
        const val EXIT_HOLD_MS = 8_000L
        const val STALE_MS = 15_000L
    }
}

/**
 * Process-wide driving state fed by GPS while a car session is attached. Location permission is already
 * declared for Wi-Fi joining; on Android 13+ it may not be granted, in which case [available] stays false
 * and every gate fails open (settings show the state so the user can grant it). No new permission is added.
 */
object DrivingState {
    @Volatile
    var driving: Boolean = false
        private set

    /** True once a speed fix arrived this session; false = no permission / no fix yet. */
    @Volatile
    var available: Boolean = false
        private set

    @Volatile
    var speedKmh: Float = 0f
        private set

    private val hysteresis = DrivingHysteresis()
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(Boolean) -> Unit>()
    private var locationManager: LocationManager? = null
    private var listener: LocationListener? = null
    private var appContext: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private val staleTick =
        object : Runnable {
            override fun run() {
                publish(hysteresis.tick(android.os.SystemClock.elapsedRealtime()))
                if (listener != null) main.postDelayed(this, 5_000L)
            }
        }

    fun addListener(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    /** Restrictions apply only when the user left them on (default on) and the car is actually moving. */
    fun restrictionsActive(context: Context): Boolean = driving && DisplayPrefs.drivingRestrictions(context)

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (listener != null) return
        val granted =
            app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            available = false
            return
        }
        val lm = app.getSystemService(LocationManager::class.java) ?: return
        val providers =
            listOf(LocationManager.GPS_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return
        val locListener =
            object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    val speed = if (location.hasSpeed()) location.speed * 3.6f else null
                    if (speed != null) {
                        available = true
                        speedKmh = speed
                    }
                    publish(hysteresis.update(speed, android.os.SystemClock.elapsedRealtime()))
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(
                    provider: String?,
                    status: Int,
                    extras: Bundle?,
                ) = Unit

                override fun onProviderEnabled(provider: String) = Unit

                override fun onProviderDisabled(provider: String) = Unit
            }
        locationManager = lm
        listener = locListener
        // 1 s fixes while projecting: timely entry into restrictions; exit is held by hysteresis anyway.
        providers.forEach { provider ->
            runCatching { lm.requestLocationUpdates(provider, 1_000L, 0f, locListener, Looper.getMainLooper()) }
        }
        main.removeCallbacks(staleTick)
        main.postDelayed(staleTick, 5_000L)
    }

    @Synchronized
    fun stop() {
        val lm = locationManager
        val locListener = listener
        if (lm != null && locListener != null) runCatching { lm.removeUpdates(locListener) }
        locationManager = null
        listener = null
        main.removeCallbacks(staleTick)
        hysteresis.reset()
        available = false
        speedKmh = 0f
        publish(false)
    }

    private fun publish(next: Boolean) {
        if (driving == next) return
        driving = next
        listeners.forEach { runCatching { it(next) } }
    }
}
