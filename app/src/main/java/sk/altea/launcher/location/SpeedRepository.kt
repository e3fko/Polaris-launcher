package sk.altea.launcher.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

data class GpsState(
    val speedKmh: Float = 0f,
    val bearing: Float? = null,
    val fixElapsedMs: Long = 0L,
    val enabled: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val altitude: Double? = null,
    val accuracyM: Float? = null,
    val satsUsed: Int = 0,
    val satsVisible: Int = 0,
    /** Signál sa stratil (5 s bez polohy) – rýchlosť už neplatí. */
    val fixLost: Boolean = false,
    /** Posledná poloha niesla aj rýchlosť (inak je speedKmh = 0 iba náhrada). */
    val speedKnown: Boolean = false,
)

/** Palubný počítač – všetko sa počíta z GPS, funguje bez internetu a bez OBD. */
data class TripState(
    // aktuálna jazda (automaticky nová po 2 h státia)
    val distanceM: Double = 0.0,
    val movingMs: Long = 0L,
    val maxKmh: Float = 0f,
    val startWall: Long = 0L,
    val startLat: Double? = null,
    val startLon: Double? = null,
    val ascentM: Double = 0.0,
    val descentM: Double = 0.0,
    // počítadlá
    val refuelM: Double = 0.0,
    val totalM: Double = 0.0,
    // výkon
    val last0100Ms: Long = 0L,
    val best0100Ms: Long = 0L,
) {
    val avgKmh: Float
        get() = if (movingMs < 60_000L) 0f else (distanceM / 1000.0 / (movingMs / 3_600_000.0)).toFloat()

    fun totalMs(now: Long): Long = if (startWall > 0) (now - startWall).coerceAtLeast(movingMs) else 0L
    fun stoppedMs(now: Long): Long = (totalMs(now) - movingMs).coerceAtLeast(0L)
    fun avgTotalKmh(now: Long): Float {
        val t = totalMs(now)
        return if (t < 60_000L) 0f else (distanceM / 1000.0 / (t / 3_600_000.0)).toFloat()
    }
}

/** Rýchlosť, poloha, satelity a trasa z GPS rádia (bez Google Play Services, bez SIM). */
class SpeedRepository(private val context: Context) {

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sp = context.getSharedPreferences("altea_trip", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(GpsState())
    val state: StateFlow<GpsState> = _state.asStateFlow()

    private val _trip = MutableStateFlow(loadTrip())
    val trip: StateFlow<TripState> = _trip.asStateFlow()

    /** Volané, keď jazda skončí (nová jazda po státí alebo ručné vynulovanie). */
    var onTripFinished: ((trip: TripState, endWall: Long, endLat: Double?, endLon: Double?) -> Unit)? = null

    private var running = false
    private var lastLoc: Location? = null
    private var lastMoveWall = sp.getLong("lastMove", 0L)
    private var updatesSinceSave = 0

    // nadmorská výška – hysterézia 5 m, aby GPS šum nepripočítaval stúpanie
    private var altRef: Double? = null

    // meranie 0–100 km/h
    private var accelArmed = false
    private var accelStart = 0L

    // Strata signálu (tunel, garáž): bez novej polohy 5 s -> rýchlosť 0 a nový stav, aby sa každá obrazovka
    // prekreslila a ukázala „--“ / „Hľadám GPS…“ namiesto poslednej rýchlosti.
    private val staleHandler = Handler(Looper.getMainLooper())
    private val staleCheck = Runnable {
        _state.value = _state.value.copy(speedKmh = 0f, fixLost = true)
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = handle(location)

        override fun onProviderEnabled(provider: String) {
            _state.value = _state.value.copy(enabled = true)
        }

        override fun onProviderDisabled(provider: String) {
            _state.value = _state.value.copy(enabled = false)
        }

        // Musí byť implementované – na Android < 11 by inak padalo (AbstractMethodError).
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
        }
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
            _state.value = _state.value.copy(satsUsed = used, satsVisible = status.satelliteCount)
        }
    }

    private fun handle(location: Location) {
        val raw = if (location.hasSpeed()) location.speed * 3.6f else 0f
        val kmh = if (raw < 2f) 0f else raw // odfiltruje GPS "drift" na mieste
        val bearing = if (location.hasBearing() && kmh >= 5f) location.bearing else _state.value.bearing
        _state.value = _state.value.copy(
            speedKmh = kmh,
            bearing = bearing,
            fixElapsedMs = SystemClock.elapsedRealtime(),
            enabled = true,
            lat = location.latitude,
            lon = location.longitude,
            altitude = if (location.hasAltitude()) location.altitude else _state.value.altitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else null,
            fixLost = false,
            speedKnown = location.hasSpeed(),
        )
        staleHandler.removeCallbacks(staleCheck)
        staleHandler.postDelayed(staleCheck, 5_500)
        updateTrip(location, kmh)
    }

    private fun updateTrip(location: Location, kmh: Float) {
        measure0100(location, kmh)
        if (location.hasAccuracy() && location.accuracy > 50f) return
        val now = System.currentTimeMillis()

        var t = _trip.value

        // nová jazda po viac ako 2 hodinách státia (počítadlá ostávajú)
        if (kmh >= 5f && lastMoveWall > 0 && now - lastMoveWall > 2 * 3_600_000L) {
            finish(t, lastMoveWall, lastLoc?.latitude, lastLoc?.longitude)
            t = newTrip(t)
            altRef = null
        }
        if (kmh >= 5f && t.startWall == 0L) {
            t = t.copy(startWall = now, startLat = location.latitude, startLon = location.longitude)
        }

        val prev = lastLoc
        if (prev != null) {
            val dtMs = (location.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1_000_000L
            if (dtMs in 1L..900_000L) {
                val d = prev.distanceTo(location)
                val avg = d / (dtMs / 1000f) * 3.6f
                if (d > 2f && avg in 3f..250f) {
                    t = t.copy(
                        distanceM = t.distanceM + d,
                        movingMs = t.movingMs + dtMs,
                        refuelM = t.refuelM + d,
                        totalM = t.totalM + d,
                    )
                }
            }
        }

        // stúpanie / klesanie
        if (location.hasAltitude()) {
            val ref = altRef
            if (ref == null) {
                altRef = location.altitude
            } else {
                val diff = location.altitude - ref
                if (abs(diff) >= 5.0) {
                    t = if (diff > 0) t.copy(ascentM = t.ascentM + diff) else t.copy(descentM = t.descentM - diff)
                    altRef = location.altitude
                }
            }
        }

        if (kmh > t.maxKmh && kmh < 260f) t = t.copy(maxKmh = kmh)
        if (kmh >= 5f) lastMoveWall = now
        _trip.value = t
        lastLoc = location

        if (++updatesSinceSave >= 15) saveTrip()
    }

    /** 0–100 km/h: štart = rozbeh zo stoja, cieľ = 100 km/h. Presnosť ±0,5 s (GPS 1×/s). */
    private fun measure0100(location: Location, kmh: Float) {
        val tMs = location.elapsedRealtimeNanos / 1_000_000L
        when {
            kmh < 2f -> {
                accelArmed = true
                accelStart = 0L
            }
            accelArmed && accelStart == 0L && kmh >= 3f -> accelStart = tMs
            accelArmed && accelStart > 0L && kmh >= 100f -> {
                val dur = tMs - accelStart
                accelArmed = false
                if (dur in 3_000L..40_000L) {
                    val t = _trip.value
                    _trip.value = t.copy(
                        last0100Ms = dur,
                        best0100Ms = if (t.best0100Ms == 0L || dur < t.best0100Ms) dur else t.best0100Ms,
                    )
                    saveTrip()
                }
            }
        }
    }

    private fun newTrip(t: TripState) = t.copy(
        distanceM = 0.0, movingMs = 0L, maxKmh = 0f, startWall = 0L, startLat = null, startLon = null,
        ascentM = 0.0, descentM = 0.0,
    )

    private fun finish(t: TripState, endWall: Long, lat: Double?, lon: Double?) {
        if (t.distanceM >= 300.0 && t.startWall > 0L) onTripFinished?.invoke(t, endWall, lat, lon)
    }

    fun resetTrip() {
        val end = if (lastMoveWall > 0L) lastMoveWall else System.currentTimeMillis()
        finish(_trip.value, end, _state.value.lat, _state.value.lon)
        _trip.value = newTrip(_trip.value)
        altRef = null
        saveTrip()
    }

    fun resetRefuel() {
        _trip.value = _trip.value.copy(refuelM = 0.0)
        saveTrip()
    }

    fun reset0100() {
        _trip.value = _trip.value.copy(last0100Ms = 0L, best0100Ms = 0L)
        saveTrip()
    }

    private fun loadTrip() = TripState(
        distanceM = sp.getFloat("dist", 0f).toDouble(),
        movingMs = sp.getLong("moving", 0L),
        maxKmh = sp.getFloat("max", 0f),
        startWall = sp.getLong("start", 0L),
        startLat = if (sp.contains("sLat")) sp.getFloat("sLat", 0f).toDouble() else null,
        startLon = if (sp.contains("sLon")) sp.getFloat("sLon", 0f).toDouble() else null,
        ascentM = sp.getFloat("asc", 0f).toDouble(),
        descentM = sp.getFloat("desc", 0f).toDouble(),
        refuelM = sp.getFloat("refuel", 0f).toDouble(),
        totalM = sp.getFloat("total", 0f).toDouble(),
        last0100Ms = sp.getLong("last0100", 0L),
        best0100Ms = sp.getLong("best0100", 0L),
    )

    private fun saveTrip() {
        updatesSinceSave = 0
        val t = _trip.value
        sp.edit()
            .putFloat("dist", t.distanceM.toFloat())
            .putLong("moving", t.movingMs)
            .putFloat("max", t.maxKmh)
            .putLong("start", t.startWall)
            .apply { if (t.startLat != null) putFloat("sLat", t.startLat.toFloat()) else remove("sLat") }
            .apply { if (t.startLon != null) putFloat("sLon", t.startLon.toFloat()) else remove("sLon") }
            .putFloat("asc", t.ascentM.toFloat())
            .putFloat("desc", t.descentM.toFloat())
            .putFloat("refuel", t.refuelM.toFloat())
            .putFloat("total", t.totalM.toFloat())
            .putLong("last0100", t.last0100Ms)
            .putLong("best0100", t.best0100Ms)
            .putLong("lastMove", lastMoveWall)
            .apply()
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun start() {
        if (running || !hasPermission()) return
        try {
            // posledná známa poloha -> mapa sa hneď vycentruje
            val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            if (last != null && _state.value.lat == null) {
                _state.value = _state.value.copy(
                    lat = last.latitude,
                    lon = last.longitude,
                    altitude = if (last.hasAltitude()) last.altitude else null,
                )
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            running = true
            _state.value = _state.value.copy(enabled = lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
        } catch (_: Exception) {
            // rádio bez GPS modulu
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.registerGnssStatusCallback(ContextCompat.getMainExecutor(context), gnssCallback)
            } else {
                lm.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
            }
        } catch (_: Exception) {
        }
    }

    fun stop() {
        if (!running) return
        lm.removeUpdates(listener)
        runCatching { lm.unregisterGnssStatusCallback(gnssCallback) }
        running = false
        lastLoc = null
        saveTrip()
    }

    companion object {
        fun formatDuration(ms: Long): String {
            val totalMin = ms / 60_000L
            val h = totalMin / 60
            val m = totalMin % 60
            return if (h > 0) "$h h $m min" else "$m min"
        }

        fun formatSeconds(ms: Long): String =
            if (ms <= 0L) "–" else String.format(java.util.Locale.forLanguageTag("sk-SK"), "%.1f s", ms / 1000.0)
    }
}
