package com.ggtech.pgps4

import kotlin.math.hypot
import kotlin.math.roundToInt

/** Radial dead zone; diagonal input retains its angle and stays inside the unit circle. */
fun mapLeftTouchStick(dx: Float, dy: Float, radius: Float): Pair<Int, Int> {
    if (!radius.isFinite() || radius <= 0f || !dx.isFinite() || !dy.isFinite()) return 128 to 128
    val distance = hypot(dx, dy)
    if (!distance.isFinite() || distance <= radius * 0.15f) return 128 to 128
    val magnitude = ((distance / radius - 0.15f) / 0.85f).coerceIn(0f, 1f)
    fun axis(delta: Float): Int {
        val value = delta / distance * magnitude
        return (128 + (value * if (value < 0f) 128f else 127f).roundToInt()).coerceIn(0, 255)
    }
    return axis(dx) to axis(dy)
}
