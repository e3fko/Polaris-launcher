package sk.altea.launcher.location

import kotlin.math.exp
import kotlin.math.sign

/**
 * Automatické priblíženie mapy podľa rýchlosti – čistá logika bez Androidu (testuje ju AutoZoomTest).
 *
 * Rýchlosť sa vyhladí, pásmo sa zmení až po prekročení hranice o [MARGIN_KMH] (spolu 4 km/h hysterézia) a keď nové
 * pásmo vydrží [HOLD_MS]. Priblíženie sa mení po jednom stupni, aby mapa stíhala kresliť dlaždice.
 */
class AutoZoom {
    /** Aktuálne pásmo (index do [LABELS]); null = ešte nebola známa rýchlosť. */
    var range: Int? = null
        private set
    private var smooth = 0.0
    private var lastAt = NONE
    private var candidate = -1
    private var candidateAt = 0L
    private var pausedUntil = NONE
    private var steppedAt = NONE

    /** Nová platná rýchlosť z GPS. */
    fun onSpeed(kmh: Float, now: Long) {
        smooth = if (lastAt == NONE || now - lastAt > GAP_MS) kmh.toDouble()
        else smooth + (kmh - smooth) * (1 - exp(-(now - lastAt).toDouble() / SMOOTH_MS))
        lastAt = now
        val current = range
        val wanted = if (current == null) rangeOf(smooth) else nextRange(smooth, current)
        when {
            current == null -> range = wanted
            wanted == current -> candidate = -1
            wanted != candidate -> {
                candidate = wanted
                candidateAt = now
            }
            now - candidateAt >= HOLD_MS -> {
                range = wanted
                candidate = -1
            }
        }
    }

    /** GPS nemá signál: pásmo ostáva, po návrate sa rýchlosť vyhladzuje odznova. */
    fun onLost() {
        lastAt = NONE
        candidate = -1
    }

    /** Používateľ mapu sám priblížil alebo posunul. */
    fun pause(now: Long) {
        pausedUntil = now + PAUSE_MS
    }

    fun resume() {
        pausedUntil = NONE
    }

    /** Priblíženie, ktoré má mapa ukázať teraz: najviac o jeden stupeň bližšie k cieľu, počas pauzy bez zmeny. */
    fun step(shown: Int, levels: List<Int>, now: Long): Int {
        val target = levels[range ?: return shown]
        if (target == shown || now < pausedUntil || (steppedAt != NONE && now - steppedAt < STEP_MS)) return shown
        steppedAt = now
        return shown + (target - shown).sign
    }

    companion object {
        val LABELS = listOf("0 – 30 km/h", "31 – 60 km/h", "61 – 100 km/h", "101 – 120 km/h", "121 km/h a viac")
        val DEFAULTS = listOf(17, 16, 15, 14, 13)
        /** Horné hranice pásiem; v polovici, aby 30,5 km/h (na displeji 31) už patrilo do ďalšieho. */
        private val LIMITS = doubleArrayOf(30.5, 60.5, 100.5, 120.5)
        const val MARGIN_KMH = 2.0
        const val HOLD_MS = 2_500L
        const val PAUSE_MS = 15_000L
        const val STEP_MS = 1_500L
        private const val SMOOTH_MS = 1_500.0
        private const val GAP_MS = 5_000L
        private const val NONE = Long.MIN_VALUE

        fun rangeOf(kmh: Double): Int = LIMITS.count { kmh >= it }

        /** Pásmo s hysteréziou okolo súčasného. */
        fun nextRange(kmh: Double, current: Int): Int {
            var r = current
            while (r < LIMITS.size && kmh >= LIMITS[r] + MARGIN_KMH) r++
            while (r > 0 && kmh < LIMITS[r - 1] - MARGIN_KMH) r--
            return r
        }
    }
}
