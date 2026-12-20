package cz.cng.stanice.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the digits in the phone itself, nothing is sent anywhere. */
object Ocr {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun read(image: Bitmap, kind: MeterKind, last: Double?): List<Double> = withContext(Dispatchers.Default) {
        // Displays and drum counters differ a lot in contrast, so several versions are tried.
        val lines = listOf(0, 1, 2, 3).flatMap { mode ->
            lines(image, mode)
        }
        OcrParser.candidates(lines, kind, last)
    }

    /** One quick attempt for a video frame; [frame] rotates through the contrast versions. Not for the main thread. */
    fun readFrame(image: Bitmap, frame: Int, kind: MeterKind, last: Double?): Double? =
        OcrParser.candidates(lines(image, frame % 4), kind, last).firstOrNull()

    private fun lines(image: Bitmap, mode: Int): List<String> {
        val text = Tasks.await(recognizer.process(InputImage.fromBitmap(prepare(image, mode), 0)))
        return text.textBlocks.flatMap { b -> b.lines.map { it.text } }
    }

    private fun prepare(src: Bitmap, mode: Int): Bitmap {
        if (mode == 0) return src
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val k = if (mode == 2) -2f else 2f
        val shift = if (mode == 2) 383f else -128f
        gray.postConcat(
            ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, shift, 0f, k, 0f, 0f, shift, 0f, 0f, k, 0f, shift, 0f, 0f, 0f, 1f, 0f)),
        )
        // Mode 3: shrinking joins the separate segments of LCD digits.
        val scale = if (mode == 3) minOf(1f, 360f / src.width) else 1f
        val out = Bitmap.createBitmap((src.width * scale).toInt().coerceAtLeast(32), (src.height * scale).toInt().coerceAtLeast(32), Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            scale(scale, scale)
            drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(gray) })
        }
        return out
    }
}
