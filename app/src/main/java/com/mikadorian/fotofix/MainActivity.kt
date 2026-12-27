package com.mikadorian.fotofix

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.mikadorian.fotofix.databinding.ActivityMainBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var cameraExecutor: ExecutorService
    private var imageCapture: ImageCapture? = null
    private var busy = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                toast(R.string.permission_denied)
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()
        binding.captureButton.setOnClickListener { takeBurst() }

        if (hasCameraPermission()) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }

            // Роздільність 1920x1440: достатньо для покращення і не вичерпує пам'ять під час обробки.
            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1920, 1440),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(resolutionSelector)
                .build()

            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            } catch (e: Exception) {
                toast(R.string.camera_error)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Знімає серію кадрів, вирівнює і усереднює їх, визначає сцену, покращує і зберігає. */
    private fun takeBurst() {
        val capture = imageCapture ?: return
        if (busy) return
        busy = true
        binding.captureButton.isEnabled = false
        binding.statusText.setText(R.string.status_capturing)

        val averager = FrameAverager()
        var rotation = 0

        fun finish() {
            val pixels = averager.result()
            if (pixels == null) {
                onBurstFinished(getString(R.string.capture_failed))
                return
            }
            val w = averager.width
            val h = averager.height
            val mode = SceneDetector.detect(pixels, w, h)
            val enhanced = ImageEnhancer.enhance(pixels, w, h, mode)
            val bitmap = Bitmap.createBitmap(enhanced, w, h, Bitmap.Config.ARGB_8888)
            val oriented = rotate(bitmap, rotation)

            val uri = saveBitmap(oriented)
            val text = if (uri == null) {
                getString(R.string.save_failed)
            } else {
                getString(
                    R.string.saved_format,
                    averager.frameCount,
                    getString(mode.labelRes)
                )
            }
            onBurstFinished(text)
        }

        fun captureNext(remaining: Int) {
            if (remaining == 0) {
                finish()
                return
            }
            capture.takePicture(
                cameraExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        try {
                            rotation = image.imageInfo.rotationDegrees
                            val bytes = image.planes[0].buffer.let { buf ->
                                ByteArray(buf.remaining()).also { buf.get(it) }
                            }
                            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bitmap != null) {
                                val argb = IntArray(bitmap.width * bitmap.height)
                                bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                                averager.add(argb, bitmap.width, bitmap.height)
                                bitmap.recycle()
                            }
                        } finally {
                            image.close()
                        }
                        captureNext(remaining - 1)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        // Якщо кадр не знявся, обробляємо те, що вже є.
                        finish()
                    }
                }
            )
        }

        captureNext(BURST_SIZE)
    }

    private fun rotate(source: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return source
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun saveBitmap(bitmap: Bitmap): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "FotoFix_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FotoFix")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        val stream = contentResolver.openOutputStream(uri) ?: return null
        stream.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return uri
    }

    /** Викликається з фонового потоку, оновлення UI виконується на головному. */
    private fun onBurstFinished(text: String) {
        runOnUiThread {
            busy = false
            binding.captureButton.isEnabled = true
            binding.statusText.text = text
        }
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val BURST_SIZE = 6
    }
}
