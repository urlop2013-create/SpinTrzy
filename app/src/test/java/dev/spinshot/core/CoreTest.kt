package dev.spinshot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

class CoreTest {
    /** Device held upright (tilted 90° about X), then turned about the world's vertical axis. */
    private fun upright(yawDegrees: Double): FloatArray {
        val a = Math.toRadians(yawDegrees)
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        return floatArrayOf(c, 0f, s, s, 0f, -c, 0f, 1f, 0f)
    }

    @Test
    fun yawAccumulatesPastFullTurnWithUprightPhone() {
        val integrator = YawIntegrator()
        for (angle in 0..450 step 5) integrator.update(upright(angle.toDouble()))
        assertEquals(450f, integrator.degrees, 0.1f)
    }

    @Test
    fun yawIsNegativeWhenTurningClockwise() {
        val integrator = YawIntegrator()
        for (angle in 0 downTo -90 step 3) integrator.update(upright(angle.toDouble()))
        assertEquals(-90f, integrator.degrees, 0.1f)
    }

    @Test
    fun rotationGateIgnoresJitterAndBacktracking() {
        val gate = FrameGate(CaptureMode.ROTATION, stepDegrees = 2f, minIntervalMs = 0)
        assertTrue(gate.offer(0, 0f))
        assertFalse(gate.offer(10, 1f))
        assertTrue(gate.offer(20, -2f)) // first movement fixes the direction
        assertFalse(gate.offer(30, 0f)) // going back
        assertFalse(gate.offer(40, -3f))
        assertTrue(gate.offer(50, -4f))
        assertEquals(3, gate.count)
        assertEquals(-4f, gate.sweepDegrees, 0.001f)
    }

    @Test
    fun timeGateUsesIntervalAndStopsAtMaximum() {
        val gate = FrameGate(CaptureMode.TIME, timeIntervalMs = 100, maxFrames = 2)
        assertTrue(gate.offer(0, 0f))
        assertFalse(gate.offer(99, 0f))
        assertTrue(gate.offer(100, 0f))
        assertTrue(gate.isFull)
        assertFalse(gate.offer(500, 0f))
    }

    @Test
    fun sweepLimitEndsRecordingInEitherDirection() {
        for (direction in listOf(1f, -1f)) {
            val gate = FrameGate(CaptureMode.ROTATION, stepDegrees = 4f, minIntervalMs = 60, sweepLimitDegrees = 90f)
            var time = 0L
            var angle = 0
            while (!gate.isDone) {
                gate.offer(time, angle * direction)
                time += 100
                angle += 2
            }
            assertTrue(gate.limitReached)
            assertEquals(90f * direction, gate.sweepDegrees, 0.001f)
            assertFalse(gate.offer(time, 100f * direction))
        }
    }

    @Test
    fun timeModeIgnoresSweepLimit() {
        val gate = FrameGate(CaptureMode.TIME, timeIntervalMs = 100, sweepLimitDegrees = 90f)
        gate.offer(0, 0f)
        gate.offer(100, 500f)
        assertFalse(gate.isDone)
    }

    @Test
    fun forgottenRecordingExpires() {
        val gate = FrameGate(CaptureMode.ROTATION, maxDurationMs = 1000)
        assertFalse(gate.isExpired(5000)) // nothing recorded yet
        gate.offer(5000, 0f)
        assertFalse(gate.isExpired(5999))
        assertTrue(gate.isExpired(6000))
        assertFalse(gate.offer(6000, 10f))
    }

    @Test
    fun qualityLevelsTradeSmoothnessForSharpness() {
        val levels = CaptureSettings.PROFILES
        assertEquals(5, levels.size)
        for ((smooth, sharp) in levels.zipWithNext()) {
            assertTrue(smooth.stepDegrees < sharp.stepDegrees)
            assertTrue(smooth.intervalMs < sharp.intervalMs)
            assertTrue(smooth.longSide < sharp.longSide)
            assertTrue(smooth.jpegQuality < sharp.jpegQuality)
            assertTrue(smooth.maxFrames > sharp.maxFrames)
        }
        // The frame cap must not cut a full turn short, and no interval may approach 2 fps.
        assertTrue(levels.all { it.maxFrames >= 360 / it.stepDegrees + 1 })
        assertTrue(CaptureSettings.INTERVALS_MS.all { it in 100..300 })
    }

    @Test
    fun settingsFollowSliderAndRejectBadValues() {
        assertEquals(100, CaptureSettings().withQuality(0).intervalMs)
        assertEquals(4, CaptureSettings().withQuality(99).quality)
        val fixed = CaptureSettings(quality = -3, intervalMs = 500, sweepLimitDegrees = 7).sanitized()
        assertEquals(0, fixed.quality)
        assertEquals(200, fixed.intervalMs)
        assertEquals(360, fixed.sweepLimitDegrees)
    }

    @Test
    fun exportLoopsForwardAndBackWithoutRepeatingEnds() {
        val plan = ExportPlanner.plan(4, minSeconds = 0)
        assertEquals(listOf(0, 1, 2, 3, 2, 1), plan.sequence)
        assertEquals(listOf(0, 1), ExportPlanner.plan(2, minSeconds = 0).sequence)
    }

    @Test
    fun exportLengthIsBoundedForAnyCapture() {
        for (count in 1..250) {
            val plan = ExportPlanner.plan(count)
            assertTrue(plan.fps in 15..24)
            assertTrue(plan.sequence.size >= 6 * plan.fps)
            assertTrue(plan.sequence.size <= 240)
            assertTrue(plan.sequence.all { it in 0 until count })
            assertTrue(count - 1 in plan.sequence)
        }
    }

    @Test
    fun exportSizesAreAlignedAndNeverUpscaled() {
        assertEquals(VideoSize(960, 1280), ExportPlanner.sizes(1200, 1600).first())
        assertEquals(listOf(VideoSize(528, 720), VideoSize(480, 640)), ExportPlanner.sizes(540, 720))
    }

    @Test
    fun yuvConversionHandlesPlanarAndPaddedSemiPlanarLayouts() {
        val red = IntArray(4) { 0xffff0000.toInt() }
        val y = ByteBuffer.allocate(16)
        val u = ByteBuffer.allocate(4)
        val v = ByteBuffer.allocate(4)
        argbToYuv420(red, 2, 2, YuvPlane(y, 8, 1), YuvPlane(u, 4, 1), YuvPlane(v, 4, 1))
        assertEquals(82, y.get(0).toInt() and 0xff)
        assertEquals(82, y.get(9).toInt() and 0xff) // second row honours the stride
        assertEquals(0, y.get(2).toInt()) // padding stays untouched
        assertEquals(90, u.get(0).toInt() and 0xff)
        assertEquals(240, v.get(0).toInt() and 0xff)

        val interleaved = ByteBuffer.allocate(8)
        val white = IntArray(8) { -1 }
        argbToYuv420(
            white, 4, 2,
            YuvPlane(ByteBuffer.allocate(8), 4, 1),
            YuvPlane(interleaved, 4, 2),
            YuvPlane((interleaved.duplicate().position(1) as ByteBuffer).slice(), 4, 2),
        )
        assertTrue((0 until 4).all { interleaved.get(it).toInt() and 0xff == 128 })
    }

    @Test
    fun fullWidthSwipeCoversWholeSequence() {
        assertEquals(-59f, Scrubbing.framesPerPixel(60, 1000, 90f, false) * 1000, 0.01f)
        assertEquals(59f, Scrubbing.framesPerPixel(60, 1000, -90f, false) * 1000, 0.01f)
        assertEquals(59f, Scrubbing.framesPerPixel(60, 1000, 90f, true) * 1000, 0.01f)
        assertEquals(0f, Scrubbing.framesPerPixel(1, 1000, 90f, false), 0f)
    }

    @Test
    fun decodeScaleRespectsMemoryBudget() {
        assertEquals(1f, Scrubbing.decodeScale(960, 1280, 10, 100_000_000), 0f)
        val scale = Scrubbing.decodeScale(960, 1280, 90, 50_000_000)
        assertTrue(960 * scale * 1280 * scale * 2 * 90 <= 50_000_000 * 1.001)
    }
}
