package dev.spinshot.core

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** [sequence] lists source frame indices in the order they appear in the video. */
data class ExportPlan(val fps: Int, val sequence: List<Int>)

data class VideoSize(val width: Int, val height: Int)

object ExportPlanner {
    /**
     * Ping-pong loop: forward, then back without repeating the two end frames. Long captures
     * are thinned evenly, so the video stays short and encoding time stays bounded.
     */
    fun plan(frameCount: Int, maxUnique: Int = 120, minSeconds: Int = 6): ExportPlan {
        require(frameCount > 0 && maxUnique > 1)
        val selected = if (frameCount <= maxUnique) {
            (0 until frameCount).toList()
        } else {
            (0 until maxUnique).map { (it * (frameCount - 1).toDouble() / (maxUnique - 1)).roundToInt() }
        }
        val back = if (selected.size > 2) selected.subList(1, selected.size - 1).asReversed() else emptyList()
        val cycle = selected + back
        val fps = (selected.size / 4f).roundToInt().coerceIn(15, 24)
        val cycles = max(1, ceil(minSeconds * fps / cycle.size.toDouble()).toInt())
        return ExportPlan(fps, List(cycles * cycle.size) { cycle[it % cycle.size] })
    }

    /**
     * Sizes to try with the encoder, largest first. Never upscales; both edges are multiples
     * of 16, which hardware H.264 encoders handle reliably.
     */
    fun sizes(width: Int, height: Int): List<VideoSize> {
        require(width > 0 && height > 0)
        return listOf(1280, 960, 640).map { longSide ->
            val scale = min(1.0, longSide.toDouble() / max(width, height))
            fun align(v: Int) = max(16, (v * scale).roundToInt() / 16 * 16)
            VideoSize(align(width), align(height))
        }.distinct()
    }
}
