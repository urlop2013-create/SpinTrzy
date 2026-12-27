package dev.spinshot.core

import kotlin.math.atan2

/**
 * Accumulates rotation about the world's vertical axis from successive 3x3 row-major
 * device-to-world rotation matrices. Working on the *change* between samples avoids the
 * gimbal-lock jumps of Euler azimuth when the phone is held upright.
 *
 * Positive = counter-clockwise seen from above.
 */
class YawIntegrator {
    private var previous: FloatArray? = null

    var degrees: Float = 0f
        private set

    fun update(matrix: FloatArray): Float {
        require(matrix.size == 9)
        previous?.let { p ->
            // Entries of delta = current * transpose(previous).
            fun delta(row: Int, col: Int) =
                matrix[row * 3] * p[col * 3] +
                    matrix[row * 3 + 1] * p[col * 3 + 1] +
                    matrix[row * 3 + 2] * p[col * 3 + 2]

            val radians = atan2(delta(1, 0) - delta(0, 1), delta(0, 0) + delta(1, 1))
            degrees += Math.toDegrees(radians.toDouble()).toFloat()
        }
        previous = matrix.copyOf()
        return degrees
    }
}
