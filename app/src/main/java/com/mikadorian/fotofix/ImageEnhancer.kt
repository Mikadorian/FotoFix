package com.mikadorian.fotofix

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Покращує усереднене зображення: баланс білого (gray world), різкість по яскравості,
 * насиченість, контраст і гамма. Параметри залежать від режиму сцени.
 */
object ImageEnhancer {

    fun enhance(pixels: IntArray, w: Int, h: Int, mode: SceneMode): IntArray {
        val n = w * h
        val r = FloatArray(n)
        val g = FloatArray(n)
        val b = FloatArray(n)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        for (i in 0 until n) {
            val c = pixels[i]
            r[i] = ((c shr 16) and 0xFF).toFloat()
            g[i] = ((c shr 8) and 0xFF).toFloat()
            b[i] = (c and 0xFF).toFloat()
            sumR += r[i]
            sumG += g[i]
            sumB += b[i]
        }

        whiteBalance(r, g, b, sumR / n, sumG / n, sumB / n)
        sharpen(r, g, b, w, h, mode.sharpen)
        adjustColor(r, g, b, mode)

        val out = IntArray(n)
        for (i in 0 until n) {
            out[i] = (0xFF shl 24) or
                (toByte(r[i]) shl 16) or
                (toByte(g[i]) shl 8) or
                toByte(b[i])
        }
        return out
    }

    /** Gray world: вважаємо середній колір сірим і вирівнюємо канали. Підсилення обмежене, щоб не було сильного зсуву. */
    private fun whiteBalance(
        r: FloatArray, g: FloatArray, b: FloatArray,
        meanR: Double, meanG: Double, meanB: Double
    ) {
        val mean = (meanR + meanG + meanB) / 3.0
        val gainR = gain(mean, meanR)
        val gainG = gain(mean, meanG)
        val gainB = gain(mean, meanB)
        for (i in r.indices) {
            r[i] = (r[i] * gainR).coerceIn(0f, 255f)
            g[i] = (g[i] * gainG).coerceIn(0f, 255f)
            b[i] = (b[i] * gainB).coerceIn(0f, 255f)
        }
    }

    private fun gain(target: Double, channel: Double): Float {
        if (channel < 1.0) return 1f
        return (target / channel).coerceIn(0.8, 1.25).toFloat()
    }

    /** Unsharp mask по яскравості: додаємо до яскравості різницю з розмитою копією. */
    private fun sharpen(r: FloatArray, g: FloatArray, b: FloatArray, w: Int, h: Int, amount: Float) {
        if (amount <= 0f) return
        val n = r.size
        val y = FloatArray(n) { 0.299f * r[it] + 0.587f * g[it] + 0.114f * b[it] }
        val blurred = boxBlur(y, w, h, RADIUS)
        for (i in 0 until n) {
            val yi = y[i]
            if (yi < 1f) continue
            val newY = (yi + amount * (yi - blurred[i])).coerceIn(0f, 255f)
            val scale = newY / yi
            r[i] = (r[i] * scale).coerceIn(0f, 255f)
            g[i] = (g[i] * scale).coerceIn(0f, 255f)
            b[i] = (b[i] * scale).coerceIn(0f, 255f)
        }
    }

    /** Насиченість, контраст і гамма. */
    private fun adjustColor(r: FloatArray, g: FloatArray, b: FloatArray, mode: SceneMode) {
        val invGamma = 1f / mode.gamma
        for (i in r.indices) {
            val lum = 0.299f * r[i] + 0.587f * g[i] + 0.114f * b[i]
            var nr = lum + (r[i] - lum) * mode.saturation
            var ng = lum + (g[i] - lum) * mode.saturation
            var nb = lum + (b[i] - lum) * mode.saturation

            nr = (nr - 128f) * mode.contrast + 128f
            ng = (ng - 128f) * mode.contrast + 128f
            nb = (nb - 128f) * mode.contrast + 128f

            r[i] = gammaCurve(nr, invGamma)
            g[i] = gammaCurve(ng, invGamma)
            b[i] = gammaCurve(nb, invGamma)
        }
    }

    private fun gammaCurve(v: Float, invGamma: Float): Float {
        val clamped = v.coerceIn(0f, 255f)
        return 255f * (clamped / 255f).pow(invGamma)
    }

    private fun toByte(v: Float): Int = v.coerceIn(0f, 255f).roundToInt()

    /** Розмиття ковзним середнім: спочатку по рядках, потім по стовпцях. */
    private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        val norm = 1f / (2 * r + 1)

        for (y in 0 until h) {
            val row = y * w
            var acc = 0f
            for (x in -r..r) acc += src[row + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = acc * norm
                acc += src[row + (x + r + 1).coerceIn(0, w - 1)] - src[row + (x - r).coerceIn(0, w - 1)]
            }
        }

        for (x in 0 until w) {
            var acc = 0f
            for (y in -r..r) acc += tmp[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = acc * norm
                acc += tmp[(y + r + 1).coerceIn(0, h - 1) * w + x] - tmp[(y - r).coerceIn(0, h - 1) * w + x]
            }
        }
        return out
    }

    private const val RADIUS = 2
}
