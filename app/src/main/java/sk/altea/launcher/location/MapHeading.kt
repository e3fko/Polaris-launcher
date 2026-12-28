package sk.altea.launcher.location

import kotlin.math.abs

/** Otočenie mapy podľa smeru jazdy – čistá logika bez Androidu (testuje ju MapHeadingTest). */
object MapHeading {
    /** Menšie zmeny sú šum GPS – mapa by sa na rovnej ceste stále chvela a prekresľovala. */
    const val MIN_CHANGE = 3f

    /** Najkratší rozdiel dvoch smerov (−180 až 180). */
    fun diff(from: Float, to: Float): Float {
        val d = ((to - from) % 360f + 360f) % 360f
        return if (d > 180f) d - 360f else d
    }

    /** Smer, ktorý má byť na mape hore. */
    fun next(shown: Float, bearing: Float): Float =
        if (abs(diff(shown, bearing)) < MIN_CHANGE) shown else (bearing % 360f + 360f) % 360f
}
