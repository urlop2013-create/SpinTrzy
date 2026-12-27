package dev.spinshot.core

import kotlin.math.min
import kotlin.math.sqrt

object Scrubbing {
    /**
     * Frames advanced per pixel of horizontal drag (signed). One swipe across the whole
     * view covers the whole sequence. For an orbit recorded with positive yaw, dragging
     * left moves forward; a negative sweep mirrors that so the object follows the finger.
     */
    fun framesPerPixel(frameCount: Int, widthPx: Int, sweepDegrees: Float, reversed: Boolean): Float {
        if (frameCount < 2 || widthPx <= 0) return 0f
        val recorded = if (sweepDegrees < 0f) 1f else -1f
        val user = if (reversed) -1f else 1f
        return recorded * user * (frameCount - 1) / widthPx
    }

    /** Scale factor (<= 1) so that all frames, at 2 bytes per pixel, fit in [budgetBytes]. */
    fun decodeScale(width: Int, height: Int, frameCount: Int, budgetBytes: Long): Float {
        val needed = width.toLong() * height * 2 * frameCount
        if (needed <= 0) return 1f
        return min(1f, sqrt(budgetBytes.toDouble() / needed).toFloat())
    }
}
