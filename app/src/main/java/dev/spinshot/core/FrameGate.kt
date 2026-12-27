package dev.spinshot.core

import kotlin.math.abs
import kotlin.math.sign

enum class CaptureMode { ROTATION, TIME }

/**
 * Decides which camera frames to keep.
 *
 * In ROTATION mode a frame is kept each time the phone turns another [stepDegrees] in the
 * direction of the first movement, so hand jitter and backtracking add no duplicates.
 * In TIME mode (no rotation sensor) frames are kept at a fixed interval.
 *
 * Recording is over ([isDone]) after [maxFrames] frames or, in ROTATION mode, once the phone
 * has turned [sweepLimitDegrees]. [isExpired] is a quiet backstop for a forgotten recording.
 */
class FrameGate(
    private val mode: CaptureMode,
    private val stepDegrees: Float = 2.5f,
    private val minIntervalMs: Long = 60,
    private val timeIntervalMs: Long = 150,
    val maxFrames: Int = 90,
    private val sweepLimitDegrees: Float = Float.POSITIVE_INFINITY,
    private val maxDurationMs: Long = 120_000,
) {
    var count = 0
        private set

    /** Signed angle between the first and the last kept frame. */
    var sweepDegrees = 0f
        private set

    val isFull get() = count >= maxFrames

    var limitReached = false
        private set

    val isDone get() = isFull || limitReached

    private var lastTimeMs = 0L
    private var lastYaw = 0f
    private var startYaw = 0f
    private var startTimeMs = 0L
    private var direction = 0f

    fun isExpired(timeMs: Long) = count > 0 && timeMs - startTimeMs >= maxDurationMs

    fun offer(timeMs: Long, yawDegrees: Float): Boolean {
        if (isDone || isExpired(timeMs)) return false
        if (count == 0) {
            startYaw = yawDegrees
            startTimeMs = timeMs
            return keep(timeMs, yawDegrees)
        }
        val elapsed = timeMs - lastTimeMs
        val wanted = when (mode) {
            CaptureMode.TIME -> elapsed >= timeIntervalMs
            CaptureMode.ROTATION -> {
                val turned = yawDegrees - lastYaw
                val forward = if (direction == 0f) abs(turned) else turned * direction
                val total = yawDegrees - startYaw
                val progress = if (direction == 0f) abs(total) else total * direction
                // Tolerance for float error accumulated by the integrator.
                limitReached = progress >= sweepLimitDegrees - 0.05f
                limitReached || (elapsed >= minIntervalMs && forward >= stepDegrees)
            }
        }
        if (!wanted) return false
        if (mode == CaptureMode.ROTATION && direction == 0f) direction = sign(yawDegrees - lastYaw)
        return keep(timeMs, yawDegrees)
    }

    private fun keep(timeMs: Long, yaw: Float): Boolean {
        lastTimeMs = timeMs
        lastYaw = yaw
        sweepDegrees = if (mode == CaptureMode.ROTATION) yaw - startYaw else 0f
        count++
        return true
    }
}
