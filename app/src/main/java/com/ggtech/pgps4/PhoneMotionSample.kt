package com.ggtech.pgps4

import kotlin.math.roundToInt

/** Bachata's optional six-axis input fields, in milli-rad/s and milli-m/s². */
internal data class PhoneMotionSample(
    val gx: Int, val gy: Int, val gz: Int, val ax: Int, val ay: Int, val az: Int
) {
    fun wireFields() = " gx=$gx gy=$gy gz=$gz ax=$ax ay=$ay az=$az"

    companion object {
        val neutral = PhoneMotionSample(0, 0, 0, 0, 0, 9807)

        fun fromDevice(gyro: FloatArray, accel: FloatArray, quarterTurns: Int): PhoneMotionSample? {
            if (gyro.size < 3 || accel.size < 3 ||
                (0..2).any { !gyro[it].isFinite() || !accel[it].isFinite() }) return null
            val g = axes(gyro, quarterTurns)
            val a = axes(accel, quarterTurns)
            return PhoneMotionSample(g[0], g[1], g[2], a[0], a[1], a[2])
        }

        private fun axes(v: FloatArray, r: Int): IntArray {
            val x = milli(v[0])
            val y = milli(v[1])
            val z = milli(v[2])
            return when (r and 3) {
                1 -> intArrayOf(y, -x, z)
                2 -> intArrayOf(-x, -y, z)
                3 -> intArrayOf(-y, x, z)
                else -> intArrayOf(x, y, z)
            }
        }

        private fun milli(v: Float) = (v.coerceIn(-1000f, 1000f) * 1000f).roundToInt()
    }
}
