package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.altea.launcher.location.AutoZoom

class AutoZoomTest {
    private val levels = AutoZoom.DEFAULTS
    private val z = AutoZoom()
    private var now = 1_000L
    private var shown = 16

    /** GPS posiela rýchlosť raz za sekundu; vracia všetky priblíženia, ktoré mapa ukázala. */
    private fun drive(kmh: Float, seconds: Int): List<Int> = (1..seconds).map {
        now += 1_000
        z.onSpeed(kmh, now)
        shown = z.step(shown, levels, now)
        shown
    }

    @Test fun rangesHaveNoGaps() {
        assertEquals(0, AutoZoom.rangeOf(0.0))
        assertEquals(0, AutoZoom.rangeOf(30.4))
        assertEquals(1, AutoZoom.rangeOf(30.5))
        assertEquals(1, AutoZoom.rangeOf(60.4))
        assertEquals(2, AutoZoom.rangeOf(60.5))
        assertEquals(2, AutoZoom.rangeOf(100.4))
        assertEquals(3, AutoZoom.rangeOf(100.5))
        assertEquals(3, AutoZoom.rangeOf(120.4))
        assertEquals(4, AutoZoom.rangeOf(120.5))
        assertEquals(4, AutoZoom.rangeOf(240.0))
    }

    @Test fun hysteresisIsFourKmh() {
        assertEquals(0, AutoZoom.nextRange(32.4, 0))
        assertEquals(1, AutoZoom.nextRange(32.5, 0))
        assertEquals(1, AutoZoom.nextRange(28.5, 1))
        assertEquals(0, AutoZoom.nextRange(28.4, 1))
        assertEquals("cez viac pásiem naraz", 4, AutoZoom.nextRange(130.0, 0))
        assertEquals("tempomat 120 ostáva v pásme", 3, AutoZoom.nextRange(121.0, 3))
        assertEquals(0, AutoZoom.nextRange(0.0, 4))
    }

    @Test fun wholeDrive() {
        drive(0f, 10)
        assertEquals(17, shown)
        drive(45f, 10)
        assertEquals(16, shown)
        drive(80f, 10)
        assertEquals(15, shown)
        drive(110f, 10)
        assertEquals(14, shown)
        drive(130f, 10)
        assertEquals(13, shown)
        val back = drive(0f, 15)
        assertEquals(17, shown)
        assertTrue("po jednom stupni: $back", (listOf(13) + back).zipWithNext().all { (a, b) -> b - a in 0..1 })
    }

    @Test fun oscillationAroundBoundaryDoesNotJump() {
        drive(28f, 5)
        repeat(20) { drive(if (it % 2 == 0) 29f else 32f, 1) }
        assertEquals(0, z.range)
    }

    @Test fun shortPeakIsIgnored() {
        drive(50f, 5)
        drive(70f, 2)
        drive(50f, 5)
        assertEquals(1, z.range)
        assertEquals(16, shown)
    }

    @Test fun gpsLossKeepsZoom() {
        drive(130f, 10)
        z.onLost()
        now += 60_000
        shown = z.step(shown, levels, now)
        assertEquals(13, shown)
        // po tuneli tá istá rýchlosť – žiadne poskočenie
        assertEquals(setOf(13), drive(125f, 5).toSet())
    }

    @Test fun nothingBeforeFirstSpeed() {
        assertNull(z.range)
        assertEquals(12, z.step(12, levels, 5_000))
    }

    @Test fun manualZoomPausesFifteenSeconds() {
        drive(45f, 5)
        shown = 19
        z.pause(now)
        assertEquals(setOf(19), drive(45f, 14).toSet())
        drive(45f, 8)
        assertEquals(16, shown)
    }

    @Test fun changedLevelIsUsed() {
        drive(45f, 5)
        now += 2_000
        assertEquals(17, z.step(16, listOf(17, 18, 15, 14, 13), now))
    }
}
