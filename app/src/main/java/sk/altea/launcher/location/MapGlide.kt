package sk.altea.launcher.location

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Plynulý pohyb mapy – čistá logika bez Androidu (testuje ju MapGlideTest).
 *
 * GPS dáva polohu asi raz za sekundu. Mapa na ňu neskočí, ale sa k nej za čas do ďalšej polohy plynulo posunie
 * a pootočí. Kreslí sa teda najviac asi o sekundu neskôr, zato nikdy nepredbieha auto (v zákrute ani pri brzdení).
 */
class MapGlide {
    var lat = 0.0
        private set
    var lon = 0.0
        private set
    /** Smer, ktorý je na mape hore. */
    var heading = 0f
        private set
    /** Smer jazdy (šípka). */
    var bearing = 0f
        private set
    /** false = ešte nebola žiadna poloha. */
    var ready = false
        private set

    private var fromLat = 0.0
    private var fromLon = 0.0
    private var fromHeading = 0f
    private var fromBearing = 0f
    private var toLat = 0.0
    private var toLon = 0.0
    private var toHeading = 0f
    private var toBearing = 0f
    private var startAt = 0L
    private var endAt = 0L
    private var fixAt = 0L

    /** Nová poloha alebo smer z GPS. */
    fun target(lat: Double, lon: Double, heading: Float, bearing: Float, now: Long) {
        if (ready) {
            if (lat == toLat && lon == toLon && heading == toHeading && bearing == toBearing) return
            step(now) // pokračuje sa z miesta, kde mapa práve je
        }
        val jump = !ready || meters(this.lat, this.lon, lat, lon) > JUMP_M
        toLat = lat
        toLon = lon
        toHeading = heading
        toBearing = bearing
        fromLat = this.lat
        fromLon = this.lon
        fromHeading = this.heading
        fromBearing = this.bearing
        startAt = now
        if (jump) {
            endAt = now
            fixAt = now
        } else if (now - fixAt >= SAME_FIX_MS) {
            // o kúsok dlhšie než rozostup polôh, aby mapa pred ďalšou polohou nezastala
            endAt = now + (now - fixAt).coerceIn(MIN_MS, MAX_MS) * 11 / 10
            fixAt = now
        } // inak je to tá istá poloha (smer prišiel o chvíľu neskôr) – koniec pohybu ostáva
        ready = true
        step(now)
    }

    /** Posunie mapu na čas [now]; true = pohyb ešte neskončil. */
    fun step(now: Long): Boolean {
        if (!ready) return false
        if (now >= endAt) {
            lat = toLat
            lon = toLon
            heading = toHeading
            bearing = toBearing
            return false
        }
        val p = (now - startAt).toDouble() / (endAt - startAt)
        lat = fromLat + (toLat - fromLat) * p
        lon = fromLon + (toLon - fromLon) * p
        heading = turn(fromHeading, toHeading, p)
        bearing = turn(fromBearing, toBearing, p)
        return true
    }

    private fun turn(from: Float, to: Float, p: Double): Float =
        ((from + MapHeading.diff(from, to) * p.toFloat()) % 360f + 360f) % 360f

    companion object {
        /** Väčšia zmena polohy (tunel, prvý signál) sa neanimuje. */
        const val JUMP_M = 500.0
        const val SAME_FIX_MS = 300L
        const val MIN_MS = 500L
        const val MAX_MS = 1_200L
        private const val M_PER_DEG = 111_320.0

        private fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
            hypot((lat2 - lat1) * M_PER_DEG, (lon2 - lon1) * M_PER_DEG * cos(lat1 * PI / 180))
    }
}
