package com.mikadorian.fotofix

import kotlin.math.max
import kotlin.math.min

/**
 * Накопичує кадри з вирівнюванням і повертає їх середнє.
 *
 * Перший кадр є опорним. Для кожного наступного кадру знаходиться зсув (dx, dy)
 * відносно опорного: спочатку грубо на зменшеній копії, потім уточнюється на повній роздільності.
 * Пікселі складаються з урахуванням зсуву, тож тремтіння рук не дає розмиття.
 * Обертання і великі зсуви цей алгоритм не компенсує.
 */
class FrameAverager {

    var width = 0
        private set
    var height = 0
        private set
    var frameCount = 0
        private set

    private var refGray = IntArray(0)
    private var refSmall = IntArray(0)
    private var smallW = 0
    private var smallH = 0

    private var sumR = IntArray(0)
    private var sumG = IntArray(0)
    private var sumB = IntArray(0)
    private var count = IntArray(0)

    /** Додає кадр у вигляді ARGB-пікселів. Повертає false, якщо розмір не збігається з опорним. */
    fun add(argb: IntArray, w: Int, h: Int): Boolean {
        if (frameCount == 0) {
            width = w
            height = h
            val n = w * h
            sumR = IntArray(n)
            sumG = IntArray(n)
            sumB = IntArray(n)
            count = IntArray(n)

            refGray = toGray(argb, w, h)
            smallW = w / SCALE
            smallH = h / SCALE
            refSmall = downscale(refGray, w, h)
            accumulate(argb, 0, 0)
        } else {
            if (w != width || h != height) return false

            val gray = toGray(argb, w, h)
            val small = downscale(gray, w, h)
            val (cx, cy) = coarseOffset(small)
            val (dx, dy) = refineOffset(gray, cx * SCALE, cy * SCALE)
            accumulate(argb, dx, dy)
        }
        frameCount++
        return true
    }

    /** Повертає усереднені ARGB-пікселі або null, якщо кадрів не було. */
    fun result(): IntArray? {
        if (frameCount == 0) return null
        val n = width * height
        val out = IntArray(n)
        for (i in 0 until n) {
            val c = max(1, count[i])
            val r = sumR[i] / c
            val g = sumG[i] / c
            val b = sumB[i] / c
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    private fun accumulate(argb: IntArray, dx: Int, dy: Int) {
        val x0 = max(0, -dx)
        val x1 = min(width, width - dx)
        val y0 = max(0, -dy)
        val y1 = min(height, height - dy)
        for (y in y0 until y1) {
            val refRow = y * width
            val srcRow = (y + dy) * width + dx
            for (x in x0 until x1) {
                val c = argb[srcRow + x]
                val i = refRow + x
                sumR[i] += (c shr 16) and 0xFF
                sumG[i] += (c shr 8) and 0xFF
                sumB[i] += c and 0xFF
                count[i]++
            }
        }
    }

    private fun coarseOffset(small: IntArray): Pair<Int, Int> {
        var best = Double.MAX_VALUE
        var bestX = 0
        var bestY = 0
        for (dy in -COARSE_RADIUS..COARSE_RADIUS) {
            for (dx in -COARSE_RADIUS..COARSE_RADIUS) {
                val c = cost(refSmall, smallW, smallH, small, smallW, smallH, dx, dy, 1)
                if (c < best) {
                    best = c
                    bestX = dx
                    bestY = dy
                }
            }
        }
        return bestX to bestY
    }

    private fun refineOffset(gray: IntArray, cx: Int, cy: Int): Pair<Int, Int> {
        var best = Double.MAX_VALUE
        var bestX = cx
        var bestY = cy
        for (dy in (cy - SCALE)..(cy + SCALE)) {
            for (dx in (cx - SCALE)..(cx + SCALE)) {
                val c = cost(refGray, width, height, gray, width, height, dx, dy, 2)
                if (c < best) {
                    best = c
                    bestX = dx
                    bestY = dy
                }
            }
        }
        return bestX to bestY
    }

    /** Середня абсолютна різниця між опорним кадром і кадром зі зсувом. Вибірка через step. */
    private fun cost(
        ref: IntArray, rw: Int, rh: Int,
        frame: IntArray, fw: Int, fh: Int,
        dx: Int, dy: Int, step: Int
    ): Double {
        val x0 = max(0, -dx)
        val x1 = min(rw, fw - dx)
        val y0 = max(0, -dy)
        val y1 = min(rh, fh - dy)
        if (x1 <= x0 || y1 <= y0) return Double.MAX_VALUE

        var sum = 0L
        var n = 0L
        var y = y0
        while (y < y1) {
            val refRow = y * rw
            val frameRow = (y + dy) * fw + dx
            var x = x0
            while (x < x1) {
                sum += kotlin.math.abs(ref[refRow + x] - frame[frameRow + x])
                n++
                x += step
            }
            y += step
        }
        return if (n == 0L) Double.MAX_VALUE else sum.toDouble() / n
    }

    private fun toGray(argb: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (i in out.indices) {
            val c = argb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            out[i] = (r * 77 + g * 150 + b * 29) shr 8
        }
        return out
    }

    private fun downscale(gray: IntArray, w: Int, h: Int): IntArray {
        val sw = w / SCALE
        val sh = h / SCALE
        val out = IntArray(sw * sh)
        for (y in 0 until sh) {
            for (x in 0 until sw) {
                var s = 0
                for (yy in 0 until SCALE) {
                    val row = (y * SCALE + yy) * w + x * SCALE
                    for (xx in 0 until SCALE) {
                        s += gray[row + xx]
                    }
                }
                out[y * sw + x] = s / (SCALE * SCALE)
            }
        }
        return out
    }

    companion object {
        private const val SCALE = 4
        private const val COARSE_RADIUS = 8
    }
}
