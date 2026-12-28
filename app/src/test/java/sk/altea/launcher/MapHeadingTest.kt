package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import sk.altea.launcher.location.MapHeading

class MapHeadingTest {
    @Test fun shortestWayAcrossNorth() {
        assertEquals(20f, MapHeading.diff(350f, 10f), 0.01f)
        assertEquals(-20f, MapHeading.diff(10f, 350f), 0.01f)
        assertEquals(180f, MapHeading.diff(0f, 180f), 0.01f)
    }

    @Test fun smallChangesAreIgnored() {
        assertEquals(90f, MapHeading.next(90f, 92.9f), 0f)
        assertEquals(359f, MapHeading.next(359f, 1f), 0f)
        assertEquals(94f, MapHeading.next(90f, 94f), 0f)
    }

    @Test fun slowCurveIsFollowed() {
        var h = 0f
        for (b in 1..90) h = MapHeading.next(h, b.toFloat())
        assertEquals(90f, h, MapHeading.MIN_CHANGE)
    }
}
