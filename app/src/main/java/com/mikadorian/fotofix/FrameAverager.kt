package com.mikadorian.fotofix

import android.graphics.Bitmap

/**
 * Накопичує кілька кадрів одного розміру і повертає їх середнє.
 * Усереднення зменшує шум: випадкові відхилення між кадрами взаємно гасяться.
 * Вирівнювання кадрів тут не робиться, тому рух у кадрі дасть легке розмиття.
 */
class FrameAverager {

    private var width = 0
    private var height = 0
    private var sumR = IntArray(0)
    private var sumG = IntArray(0)
    private var sumB = IntArray(0)
    private var count = 0

    val frameCount: Int
        get() = count

    /** Додає кадр. Повертає false, якщо розмір кадру не збігається з першим. */
    fun add(bitmap: Bitmap): Boolean {
        if (count == 0) {
            width = bitmap.width
            height = bitmap.height
            val size = width * height
            sumR = IntArray(size)
            sumG = IntArray(size)
            sumB = IntArray(size)
        } else if (bitmap.width != width || bitmap.height != height) {
            return false
        }

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        for (i in pixels.indices) {
            val c = pixels[i]
            sumR[i] += (c shr 16) and 0xFF
            sumG[i] += (c shr 8) and 0xFF
            sumB[i] += c and 0xFF
        }
        count++
        return true
    }

    /** Повертає середнє зображення або null, якщо кадрів не було. */
    fun average(): Bitmap? {
        if (count == 0) return null

        val out = IntArray(width * height)
        for (i in out.indices) {
            val r = sumR[i] / count
            val g = sumG[i] / count
            val b = sumB[i] / count
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888)
    }
}
