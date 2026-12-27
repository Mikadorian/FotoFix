package com.mikadorian.fotofix

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions

/** Режими обробки. Значення підібрані помірно, їх можна змінювати. */
enum class SceneMode(
    val labelRes: Int,
    val sharpen: Float,
    val saturation: Float,
    val contrast: Float,
    val gamma: Float
) {
    DEFAULT(R.string.scene_default, 0.6f, 1.05f, 1.05f, 1.0f),
    PORTRAIT(R.string.scene_portrait, 0.3f, 1.0f, 1.0f, 1.0f),
    LANDSCAPE(R.string.scene_landscape, 0.9f, 1.15f, 1.08f, 1.0f),
    FOOD(R.string.scene_food, 0.6f, 1.12f, 1.05f, 1.0f),
    NIGHT(R.string.scene_night, 0.4f, 1.05f, 1.1f, 1.35f)
}

/**
 * Визначає сцену. Спочатку перевіряє яскравість (темно → нічний режим),
 * потім запитує ML Kit і вибирає режим за найвпевненішою міткою.
 */
object SceneDetector {

    private const val NIGHT_LUMA_THRESHOLD = 60f
    private const val MIN_CONFIDENCE = 0.6f

    private val keywords = mapOf(
        SceneMode.FOOD to listOf("food", "dish", "meal", "fruit", "vegetable", "dessert", "cuisine"),
        SceneMode.PORTRAIT to listOf("face", "person", "portrait", "smile", "selfie", "people", "human"),
        SceneMode.LANDSCAPE to listOf(
            "sky", "mountain", "tree", "plant", "forest", "beach", "sea",
            "landscape", "grass", "water", "nature", "cloud", "sunset", "lake"
        )
    )

    fun detect(pixels: IntArray, w: Int, h: Int): SceneMode {
        if (meanLuminance(pixels) < NIGHT_LUMA_THRESHOLD) return SceneMode.NIGHT

        val bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
        return try {
            val labels = Tasks.await(labeler.process(InputImage.fromBitmap(bitmap, 0)))
            pickMode(labels.map { it.text to it.confidence })
        } catch (e: Exception) {
            SceneMode.DEFAULT
        } finally {
            labeler.close()
            bitmap.recycle()
        }
    }

    private fun pickMode(labels: List<Pair<String, Float>>): SceneMode {
        var best = SceneMode.DEFAULT
        var bestConfidence = MIN_CONFIDENCE
        for ((text, confidence) in labels) {
            if (confidence < bestConfidence) continue
            val lower = text.lowercase()
            for ((mode, words) in keywords) {
                if (words.any { lower.contains(it) }) {
                    best = mode
                    bestConfidence = confidence
                }
            }
        }
        return best
    }

    private fun meanLuminance(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 0f
        var sum = 0L
        for (c in pixels) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            sum += (r * 77 + g * 150 + b * 29) shr 8
        }
        return sum.toFloat() / pixels.size
    }
}
