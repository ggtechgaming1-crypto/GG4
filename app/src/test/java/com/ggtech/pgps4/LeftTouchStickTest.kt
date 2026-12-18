package com.ggtech.pgps4

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeftTouchStickTest {
    @Test fun deadZoneAndInvalidInputAreNeutral() {
        assertEquals(128 to 128, mapLeftTouchStick(10f, 10f, 100f))
        assertEquals(128 to 128, mapLeftTouchStick(Float.NaN, 0f, 100f))
        assertEquals(128 to 128, mapLeftTouchStick(20f, 20f, 0f))
    }

    @Test fun cardinalAndDiagonalDirectionsStayInRange() {
        assertEquals(255 to 128, mapLeftTouchStick(100f, 0f, 100f))
        assertEquals(0 to 128, mapLeftTouchStick(-100f, 0f, 100f))
        assertEquals(128 to 0, mapLeftTouchStick(0f, -100f, 100f))
        assertEquals(128 to 255, mapLeftTouchStick(0f, 100f, 100f))
        for (dx in listOf(-100f, 100f)) for (dy in listOf(-100f, 100f)) {
            val (x, y) = mapLeftTouchStick(dx, dy, 100f)
            assertTrue((x > 128) == (dx > 0) && (y > 128) == (dy > 0))
            assertTrue(hypot((x - 128) / 128f, (y - 128) / 128f) <= 1.01f)
        }
    }

    @Test fun lightDragIsNotDigitalFullTilt() {
        val (x, y) = mapLeftTouchStick(30f, 0f, 100f)
        assertTrue(x in 129..254)
        assertEquals(128, y)
    }
}
