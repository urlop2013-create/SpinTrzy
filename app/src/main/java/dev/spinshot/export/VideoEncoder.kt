package dev.spinshot.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import dev.spinshot.core.ExportPlanner
import dev.spinshot.core.VideoSize
import dev.spinshot.core.YuvPlane
import dev.spinshot.core.argbToYuv420
import dev.spinshot.data.Capture
import java.io.File
import java.io.IOException
import kotlin.math.max

private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
private const val TIMEOUT_US = 10_000L
private const val DEADLINE_MS = 120_000L

/**
 * Encodes a capture as an H.264 MP4. Only one decoded frame is held at a time, so memory
 * use does not grow with the length of the capture.
 */
object VideoEncoder {

    fun encode(capture: Capture, output: File, onProgress: (Float) -> Unit) {
        val plan = ExportPlanner.plan(capture.frames.size)
        val first = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(capture.frames.first().path, first)
        if (first.outWidth <= 0 || first.outHeight <= 0) throw IOException("Unreadable frame")

        val (codec, size) = openEncoder(ExportPlanner.sizes(first.outWidth, first.outHeight), plan.fps)
        var muxer: MediaMuxer? = null
        val target = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        try {
            codec.start()
            val writer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = writer
            val canvas = Canvas(target)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val pixels = IntArray(size.width * size.height)
            val info = MediaCodec.BufferInfo()
            val deadline = SystemClock.elapsedRealtime() + DEADLINE_MS
            var track = -1
            var loaded = -1
            var queued = 0
            var finished = false

            // Feed and drain in one loop: a full output side would otherwise block the input.
            while (!finished) {
                if (SystemClock.elapsedRealtime() > deadline) throw IOException("Export timed out")

                if (queued <= plan.sequence.size) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val timeUs = queued * 1_000_000L / plan.fps
                        if (queued == plan.sequence.size) {
                            codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        } else {
                            val source = plan.sequence[queued]
                            if (source != loaded) {
                                drawCentered(capture.frames[source], canvas, paint, size)
                                target.getPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
                                loaded = source
                            }
                            // Read the capacity first: getInputImage() invalidates the buffer.
                            val capacity = codec.getInputBuffer(index)!!.capacity()
                            val image = codec.getInputImage(index) ?: throw IOException("No input image")
                            val (y, u, v) = image.planes.map { YuvPlane(it.buffer, it.rowStride, it.pixelStride) }
                            argbToYuv420(pixels, size.width, size.height, y, u, v)
                            val bytes = minOf(capacity, y.rowStride * size.height * 3 / 2)
                            codec.queueInputBuffer(index, 0, bytes, timeUs, 0)
                            onProgress(queued / plan.sequence.size.toFloat())
                        }
                        queued++
                    }
                }

                while (true) {
                    // Once all input is queued, wait for output instead of spinning.
                    val wait = if (queued > plan.sequence.size) TIMEOUT_US else 0L
                    val index = codec.dequeueOutputBuffer(info, wait)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = writer.addTrack(codec.outputFormat)
                        writer.start()
                        continue
                    }
                    if (index < 0) break
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!isConfig && info.size > 0) {
                        check(track >= 0) { "Encoder produced data before its format" }
                        writer.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        finished = true
                        break
                    }
                }
            }
            // Finalizes the file; a failure here must fail the export.
            writer.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
            target.recycle()
        }
    }

    private fun openEncoder(sizes: List<VideoSize>, fps: Int): Pair<MediaCodec, VideoSize> {
        var failure: Exception? = null
        for (size in sizes) {
            val codec = MediaCodec.createEncoderByType(MIME)
            try {
                val format = MediaFormat.createVideoFormat(MIME, size.width, size.height).apply {
                    setInteger(
                        MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
                    )
                    val bitrate = (size.width * size.height * fps * 0.14).toInt()
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate.coerceIn(2_000_000, 10_000_000))
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                }
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return codec to size
            } catch (e: Exception) {
                codec.release()
                failure = e
            }
        }
        throw IOException("No usable H.264 encoder", failure)
    }

    /** Scales to cover the video frame; alignment to 16 px trims at most a thin edge. */
    private fun drawCentered(file: File, canvas: Canvas, paint: Paint, size: VideoSize) {
        val frame = BitmapFactory.decodeFile(file.path) ?: throw IOException("Unreadable frame $file")
        val scale = max(size.width / frame.width.toFloat(), size.height / frame.height.toFloat())
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((size.width - frame.width * scale) / 2, (size.height - frame.height * scale) / 2)
        }
        canvas.drawBitmap(frame, matrix, paint)
        frame.recycle()
    }
}
