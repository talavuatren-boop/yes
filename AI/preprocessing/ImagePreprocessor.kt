package ai.preprocessing

import kotlin.math.*

/**
 * Pure-JVM grayscale image representation for OMR and Video Sheet-Frame analysis.
 */
data class GrayImage(
    val width: Int,
    val height: Int,
    val luma: ByteArray // row-major 0..255 unsigned
) {
    fun getPixel(x: Int, y: Int): Int {
        if (x !in 0 until width || y !in 0 until height) return 255
        return luma[y * width + x].toInt() and 0xFF
    }
}

data class BinaryImage(
    val width: Int,
    val height: Int,
    val ink: BooleanArray // true = dark ink pixel
) {
    fun isInk(x: Int, y: Int): Boolean =
        x in 0 until width && y in 0 until height && ink[y * width + x]

    fun inkCountInBox(x0: Int, y0: Int, x1: Int, y1: Int): Int {
        val lx = x0.coerceIn(0, width - 1)
        val rx = x1.coerceIn(0, width - 1)
        val ty = y0.coerceIn(0, height - 1)
        val by = y1.coerceIn(0, height - 1)
        if (lx > rx || ty > by) return 0
        var c = 0
        for (y in ty..by) {
            val row = y * width
            for (x in lx..rx) if (ink[row + x]) c++
        }
        return c
    }

    fun inkFillRatio(x0: Int, y0: Int, x1: Int, y1: Int): Float {
        val lx = x0.coerceIn(0, width - 1)
        val rx = x1.coerceIn(0, width - 1)
        val ty = y0.coerceIn(0, height - 1)
        val by = y1.coerceIn(0, height - 1)
        if (lx > rx || ty > by) return 0f
        val area = ((rx - lx + 1) * (by - ty + 1)).coerceAtLeast(1)
        return inkCountInBox(lx, ty, rx, by).toFloat() / area
    }
}

data class PreprocessResult(
    val binary: BinaryImage,
    val skewDegrees: Double,
    val adaptiveWindowPx: Int,
    val wasDenoised: Boolean
)

/**
 * Independent preprocessing pipeline:
 * 1. Projection-variance skew estimation (-7°..+7°) and bilinear rotation (skipped when angle < 0.25° or disabled for vector PDFs).
 * 2. Fast integral-image adaptive thresholding (handles uneven shadows & low-contrast scans cleanly).
 * 3. Isolated single-pixel speck removal without breaking thin staff lines or accidental bars.
 */
object ImagePreprocessor {

    fun process(image: GrayImage, enableDeskew: Boolean = true): PreprocessResult {
        var skew = 0.0
        val aligned = if (enableDeskew) {
            skew = estimateSkewDegrees(image)
            if (abs(skew) >= 0.25) rotateBilinear(image, -skew) else image
        } else {
            image
        }

        // Compute adaptive binarization window proportional to image width
        val winRadius = (aligned.width / 80).coerceIn(10, 32)
        val binaryRaw = adaptiveBinarize(aligned, winRadius = winRadius, offsetT = 0.14)
        val (denoised, changed) = removeIsolatedSpecks(binaryRaw)
        return PreprocessResult(
            binary = denoised,
            skewDegrees = skew,
            adaptiveWindowPx = winRadius * 2 + 1,
            wasDenoised = changed
        )
    }

    fun fromArgbPixels(argb: IntArray, width: Int, height: Int): GrayImage {
        val luma = ByteArray(width * height)
        for (i in luma.indices) {
            val c = argb[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = ((r * 77 + g * 150 + b * 29) ushr 8).toByte()
        }
        return GrayImage(width, height, luma)
    }

    private fun estimateSkewDegrees(image: GrayImage): Double {
        // Downsample for fast skew search while preserving horizontal staff line energy
        val step = max(1, image.width / 500)
        val sw = image.width / step
        val sh = image.height / step
        if (sw < 40 || sh < 40) return 0.0

        val dark = ArrayList<Pair<Int, Int>>(sw * sh / 10)
        for (y in 0 until sh) {
            val oy = y * step
            for (x in 0 until sw) {
                if (image.getPixel(x * step, oy) < 150) {
                    dark.add(x to y)
                }
            }
        }
        if (dark.size < 80) return 0.0
        val stride = max(1, dark.size / 4000)

        fun varianceAtAngle(deg: Double): Double {
            val rad = Math.toRadians(deg)
            val sinA = sin(rad)
            val cosA = cos(rad)
            val bins = IntArray(sh + 40)
            val halfH = sh * 0.5
            val halfW = sw * 0.5
            var idx = 0
            while (idx < dark.size) {
                val (x, y) = dark[idx]
                val ry = (-(x - halfW) * sinA + (y - halfH) * cosA + halfH + 20).roundToInt()
                if (ry in bins.indices) bins[ry]++
                idx += stride
            }
            var sum = 0.0
            var sq = 0.0
            for (b in bins) {
                sum += b
                sq += b.toDouble() * b
            }
            val mean = sum / bins.size
            return sq / bins.size - mean * mean
        }

        // Coarse search -7..+7 step 0.5°, then fine search ±0.6° step 0.1°
        var bestDeg = 0.0
        var bestVar = -1.0
        var a = -7.0
        while (a <= 7.001) {
            val v = varianceAtAngle(a)
            if (v > bestVar) {
                bestVar = v
                bestDeg = a
            }
            a += 0.5
        }
        var f = bestDeg - 0.6
        while (f <= bestDeg + 0.601) {
            val v = varianceAtAngle(f)
            if (v > bestVar) {
                bestVar = v
                bestDeg = f
            }
            f += 0.1
        }
        return bestDeg
    }

    private fun rotateBilinear(src: GrayImage, degrees: Double): GrayImage {
        val rad = Math.toRadians(degrees)
        val cosA = cos(rad)
        val sinA = sin(rad)
        val cx = src.width * 0.5
        val cy = src.height * 0.5
        val dst = ByteArray(src.width * src.height)
        for (y in 0 until src.height) {
            val dy = y - cy
            val rowOff = y * src.width
            for (x in 0 until src.width) {
                val dx = x - cx
                val sx = dx * cosA + dy * sinA + cx
                val sy = -dx * sinA + dy * cosA + cy
                val ix = floor(sx).toInt()
                val iy = floor(sy).toInt()
                if (ix < 0 || iy < 0 || ix >= src.width - 1 || iy >= src.height - 1) {
                    dst[rowOff + x] = 255.toByte()
                } else {
                    val fx = sx - ix
                    val fy = sy - iy
                    val p00 = src.getPixel(ix, iy)
                    val p10 = src.getPixel(ix + 1, iy)
                    val p01 = src.getPixel(ix, iy + 1)
                    val p11 = src.getPixel(ix + 1, iy + 1)
                    val v = ((p00 * (1 - fx) + p10 * fx) * (1 - fy) + (p01 * (1 - fx) + p11 * fx) * fy)
                        .roundToInt().coerceIn(0, 255)
                    dst[rowOff + x] = v.toByte()
                }
            }
        }
        return GrayImage(src.width, src.height, dst)
    }

    private fun adaptiveBinarize(img: GrayImage, winRadius: Int, offsetT: Double): BinaryImage {
        val w = img.width
        val h = img.height
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 1..h) {
            var rowSum = 0L
            val imgRow = (y - 1) * w
            val curOff = y * (w + 1)
            val prevOff = (y - 1) * (w + 1)
            for (x in 1..w) {
                rowSum += img.luma[imgRow + x - 1].toInt() and 0xFF
                integral[curOff + x] = integral[prevOff + x] + rowSum
            }
        }
        val ink = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - winRadius)
            val y1 = min(h - 1, y + winRadius)
            val rowOff = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - winRadius)
                val x1 = min(w - 1, x + winRadius)
                val count = ((x1 - x0 + 1) * (y1 - y0 + 1)).toLong()
                val sum = integral[(y1 + 1) * (w + 1) + (x1 + 1)] -
                    integral[y0 * (w + 1) + (x1 + 1)] -
                    integral[(y1 + 1) * (w + 1) + x0] +
                    integral[y0 * (w + 1) + x0]
                val mean = sum.toDouble() / count
                val pix = img.luma[rowOff + x].toInt() and 0xFF
                // Absolute dark floor preserves clean thin anti-aliased lines on white pages while ignoring uniform grey paper
                ink[rowOff + x] = pix < min(mean * (1.0 - offsetT), 205.0)
            }
        }
        return BinaryImage(w, h, ink)
    }

    private fun removeIsolatedSpecks(src: BinaryImage): Pair<BinaryImage, Boolean> {
        val w = src.width
        val h = src.height
        val dst = src.ink.copyOf()
        var removed = false
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                if (!src.ink[row + x]) continue
                var neighbors = 0
                for (dy in -1..1) {
                    val nr = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        if (src.ink[nr + x + dx]) neighbors++
                    }
                }
                if (neighbors == 0) {
                    dst[row + x] = false
                    removed = true
                }
            }
        }
        return BinaryImage(w, h, dst) to removed
    }
}
