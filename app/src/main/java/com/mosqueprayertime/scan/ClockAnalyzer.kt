package com.mosqueprayertime.scan

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.mosqueprayertime.scanner.ClockScanner
import com.mosqueprayertime.scanner.FrameVoter
import com.mosqueprayertime.scanner.RgbImage
import com.mosqueprayertime.scanner.ScanResult
import java.util.concurrent.atomic.AtomicBoolean

/** Live state reported to the UI after every analysed frame. */
data class LiveScanState(
    val lastFrame: ScanResult? = null,
    val guess: FrameVoter.Consensus? = null,
    val progress: Float = 0f,
    val framesAnalysed: Int = 0,
    val rowsSeen: Int = 0,
)

/**
 * CameraX analyzer: converts each frame, runs the LED scanner on the central guide area, and
 * votes across frames. Calls [onConsensus] once when every prayer has a stable reading.
 */
class ClockAnalyzer(
    private val onState: (LiveScanState) -> Unit,
    private val onConsensus: (FrameVoter.Consensus) -> Unit,
) : ImageAnalysis.Analyzer {

    private val scanner = ClockScanner()
    private val voter = FrameVoter(requiredVotes = 4, window = 10)
    private val done = AtomicBoolean(false)
    private var frames = 0

    fun reset() {
        voter.reset(); frames = 0; done.set(false)
    }

    override fun analyze(image: ImageProxy) {
        try {
            if (done.get()) return
            val rgb = image.toRgbImage().rotated(image.imageInfo.rotationDegrees).guideArea()
            val result = scanner.scan(rgb)
            voter.add(result)
            frames++
            onState(
                LiveScanState(
                    lastFrame = result,
                    guess = voter.bestGuess(),
                    progress = voter.progress(),
                    framesAnalysed = frames,
                    rowsSeen = result.allRows.count { it.time != null },
                ),
            )
            voter.consensus()?.let { if (done.compareAndSet(false, true)) onConsensus(it) }
        } finally {
            image.close()
        }
    }
}

/** The on-screen guide frame covers the central area; ignore the rest of the scene. */
fun RgbImage.guideArea(): RgbImage =
    crop((width * 0.08).toInt(), (height * 0.10).toInt(), (width * 0.92).toInt(), (height * 0.90).toInt())

fun ImageProxy.toRgbImage(): RgbImage = toBitmap().toRgbImage()

fun Bitmap.toRgbImage(): RgbImage {
    val bmp = if (config == Bitmap.Config.ARGB_8888) this else copy(Bitmap.Config.ARGB_8888, false)
    val px = IntArray(bmp.width * bmp.height)
    bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
    return RgbImage(bmp.width, bmp.height, px)
}

/** Decodes a gallery photo, subsampled so the long side is at most ~2400 px. */
fun ContentResolver.decodeForScan(uri: Uri): RgbImage? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2400) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val bmp = openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
    return bmp.toRgbImage()
}
