package dev.spinshot.core

import java.nio.ByteBuffer

class YuvPlane(val buffer: ByteBuffer, val rowStride: Int, val pixelStride: Int)

/**
 * ARGB to YUV 4:2:0, BT.601 limited range. Works with planar and semi-planar layouts
 * because every write goes through the plane's own strides. Width and height must be even.
 */
fun argbToYuv420(argb: IntArray, width: Int, height: Int, y: YuvPlane, u: YuvPlane, v: YuvPlane) {
    require(width % 2 == 0 && height % 2 == 0 && argb.size >= width * height)
    for (row in 0 until height) {
        for (col in 0 until width) {
            val c = argb[row * width + col]
            val r = c shr 16 and 0xff
            val g = c shr 8 and 0xff
            val b = c and 0xff
            val luma = (66 * r + 129 * g + 25 * b + 128 shr 8) + 16
            y.buffer.put(row * y.rowStride + col * y.pixelStride, luma.toByte())
        }
    }
    for (row in 0 until height / 2) {
        for (col in 0 until width / 2) {
            // One chroma sample per 2x2 block: average its four pixels.
            var r = 0
            var g = 0
            var b = 0
            for (i in 0 until 4) {
                val c = argb[(row * 2 + i / 2) * width + col * 2 + i % 2]
                r += c shr 16 and 0xff
                g += c shr 8 and 0xff
                b += c and 0xff
            }
            r /= 4
            g /= 4
            b /= 4
            val cb = (-38 * r - 74 * g + 112 * b + 128 shr 8) + 128
            val cr = (112 * r - 94 * g - 18 * b + 128 shr 8) + 128
            u.buffer.put(row * u.rowStride + col * u.pixelStride, cb.toByte())
            v.buffer.put(row * v.rowStride + col * v.pixelStride, cr.toByte())
        }
    }
}
