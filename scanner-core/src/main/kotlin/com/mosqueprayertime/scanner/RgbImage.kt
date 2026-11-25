package com.mosqueprayertime.scanner

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Minimal platform-independent image: packed ARGB pixels, row-major.
 * Android converts camera frames / bitmaps into this; tests load JPEGs into it.
 */
class RgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0) { "empty image" }
        require(pixels.size == width * height) { "pixel buffer size mismatch" }
    }

    /**
     * Returns a copy whose longest side is within [minSide, maxSide].
     * Downscaling uses box averaging (keeps thin LED strokes), upscaling is bilinear.
     */
    fun resizedToFit(maxSide: Int = 1280, minSide: Int = 800): RgbImage {
        val longest = max(width, height)
        return when {
            longest > maxSide -> resize(maxSide.toDouble() / longest)
            longest < minSide -> resize(minSide.toDouble() / longest)
            else -> this
        }
    }

    fun resize(scale: Double): RgbImage {
        val nw = max(1, (width * scale).roundToInt())
        val nh = max(1, (height * scale).roundToInt())
        return if (scale < 1.0) boxDownscale(nw, nh) else bilinear(nw, nh)
    }

    private fun boxDownscale(nw: Int, nh: Int): RgbImage {
        val out = IntArray(nw * nh)
        val sx = width.toDouble() / nw
        val sy = height.toDouble() / nh
        for (y in 0 until nh) {
            val y0 = (y * sy).toInt()
            val y1 = min(height, max(y0 + 1, ((y + 1) * sy).toInt()))
            for (x in 0 until nw) {
                val x0 = (x * sx).toInt()
                val x1 = min(width, max(x0 + 1, ((x + 1) * sx).toInt()))
                var r = 0; var g = 0; var b = 0; var n = 0
                for (yy in y0 until y1) {
                    val base = yy * width
                    for (xx in x0 until x1) {
                        val p = pixels[base + xx]
                        r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
                    }
                }
                out[y * nw + x] = argb(r / n, g / n, b / n)
            }
        }
        return RgbImage(nw, nh, out)
    }

    private fun bilinear(nw: Int, nh: Int): RgbImage {
        val out = IntArray(nw * nh)
        for (y in 0 until nh) {
            val fy = ((y + 0.5) * height / nh - 0.5).coerceIn(0.0, height - 1.0)
            val y0 = fy.toInt(); val y1 = min(height - 1, y0 + 1); val wy = fy - y0
            for (x in 0 until nw) {
                val fx = ((x + 0.5) * width / nw - 0.5).coerceIn(0.0, width - 1.0)
                val x0 = fx.toInt(); val x1 = min(width - 1, x0 + 1); val wx = fx - x0
                val p00 = pixels[y0 * width + x0]; val p01 = pixels[y0 * width + x1]
                val p10 = pixels[y1 * width + x0]; val p11 = pixels[y1 * width + x1]
                fun ch(shift: Int): Int {
                    val a = ((p00 shr shift) and 0xFF) * (1 - wx) + ((p01 shr shift) and 0xFF) * wx
                    val b = ((p10 shr shift) and 0xFF) * (1 - wx) + ((p11 shr shift) and 0xFF) * wx
                    return (a * (1 - wy) + b * wy).roundToInt()
                }
                out[y * nw + x] = argb(ch(16), ch(8), ch(0))
            }
        }
        return RgbImage(nw, nh, out)
    }

    /** Rotates clockwise by 0/90/180/270 degrees (camera frames arrive in sensor orientation). */
    fun rotated(degrees: Int): RgbImage {
        return when (((degrees % 360) + 360) % 360) {
            0 -> this
            90 -> {
                val out = IntArray(pixels.size)
                for (y in 0 until height) for (x in 0 until width) out[x * height + (height - 1 - y)] = pixels[y * width + x]
                RgbImage(height, width, out)
            }
            180 -> RgbImage(width, height, pixels.reversedArray())
            270 -> {
                val out = IntArray(pixels.size)
                for (y in 0 until height) for (x in 0 until width) out[(width - 1 - x) * height + y] = pixels[y * width + x]
                RgbImage(height, width, out)
            }
            else -> throw IllegalArgumentException("rotation $degrees")
        }
    }

    /** Copy of a sub-rectangle (clamped to the image). */
    fun crop(left: Int, top: Int, right: Int, bottom: Int): RgbImage {
        val l = left.coerceIn(0, width - 1); val t = top.coerceIn(0, height - 1)
        val r = right.coerceIn(l + 1, width); val b = bottom.coerceIn(t + 1, height)
        val w = r - l; val h = b - t
        val out = IntArray(w * h)
        for (y in 0 until h) System.arraycopy(pixels, (t + y) * width + l, out, y * w, w)
        return RgbImage(w, h, out)
    }

    companion object {
        fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

        /**
         * Per-pixel maximum of several equally sized frames. LED clocks are multiplexed,
         * so any single exposure can miss segments; the max keeps every segment that was lit
         * in at least one frame. Only valid for frames from a steady camera.
         */
        fun maxFuse(frames: List<RgbImage>): RgbImage {
            require(frames.isNotEmpty())
            val f0 = frames[0]
            val out = f0.pixels.copyOf()
            for (f in frames.drop(1)) {
                require(f.width == f0.width && f.height == f0.height) { "frame size mismatch" }
                for (i in out.indices) {
                    val a = out[i]; val b = f.pixels[i]
                    out[i] = argb(
                        max((a shr 16) and 0xFF, (b shr 16) and 0xFF),
                        max((a shr 8) and 0xFF, (b shr 8) and 0xFF),
                        max(a and 0xFF, b and 0xFF),
                    )
                }
            }
            return RgbImage(f0.width, f0.height, out)
        }
    }
}
