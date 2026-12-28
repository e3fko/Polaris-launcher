package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.altea.launcher.location.MapGlide

class MapGlideTest {
    private val step = 0.0001 // asi 11 m

    @Test fun firstPositionIsShownAtOnce() {
        val g = MapGlide()
        assertFalse(g.ready)
        g.target(48.0, 17.0, 90f, 90f, 1_000)
        assertTrue(g.ready)
        assertEquals(48.0, g.lat, 0.0)
        assertEquals(90f, g.heading, 0f)
        assertFalse(g.step(1_000))
    }

    @Test fun steadyDriveNeverStopsOrJumps() {
        val g = MapGlide()
        g.target(48.0, 17.0, 0f, 0f, 0)
        var last = 48.0
        for (t in 0L..20_000L step 33) {
            val fix = t / 1000
            g.target(48.0 + fix * step, 17.0, 0f, 0f, t)
            g.step(t)
            val d = g.lat - last
            if (t > 3_000) assertTrue("t=$t d=$d", d > step * 0.02 && d < step * 0.05) // rovnomerne ≈ 0,033 kroku
            assertTrue(g.lat <= 48.0 + fix * step + 1e-12) // nepredbieha
            last = g.lat
        }
    }

    @Test fun turnsTheShortWayAcrossNorth() {
        val g = MapGlide()
        g.target(48.0, 17.0, 350f, 350f, 0)
        g.target(48.0 + step, 17.0, 10f, 10f, 1_000)
        g.step(1_000 + 550)
        assertEquals(0f, (g.heading + 180f) % 360f - 180f, 0.1f)
        assertFalse(g.step(3_000))
        assertEquals(10f, g.heading, 0f)
    }

    @Test fun lateHeadingKeepsTheTiming() {
        val g = MapGlide()
        g.target(48.0, 17.0, 0f, 0f, 0)
        g.target(48.0 + step, 17.0, 0f, 0f, 1_000)
        g.target(48.0 + step, 17.0, 20f, 20f, 1_016)
        assertTrue(g.step(2_099))
        assertFalse(g.step(2_100))
        assertEquals(20f, g.heading, 0f)
    }

    @Test fun farPositionJumps() {
        val g = MapGlide()
        g.target(48.0, 17.0, 0f, 0f, 0)
        g.target(48.1, 17.0, 0f, 0f, 1_000)
        assertEquals(48.1, g.lat, 0.0)
    }
}
