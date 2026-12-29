package ei.ulo.trackseedmobile.ar

import android.content.res.AssetManager
import android.graphics.Bitmap
import com.google.ar.core.Frame
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.CARS
import io.github.sceneview.ar.arcore.cameraImage
import io.github.sceneview.ar.arcore.toArgbBitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Only a starting point: adjust it with real photos from the app. */
private const val MIN_CONFIDENCE = 0.6f

/** The car the model sees, or a null [name] when it is not sure or sees something that is not one of [CARS]. */
data class CarGuess(val name: String?, val confidence: Float)

internal fun carGuess(classes: List<String>, scores: FloatArray): CarGuess {
    val best = scores.indices.maxBy { scores[it] }
    return CarGuess(classes[best].takeIf { it in CARS && scores[best] >= MIN_CONFIDENCE }, scores[best])
}

/**
 * Tells which car is in a picture, with the MobileNetV2 in assets/car_classifier.tflite. The model, its class names
 * (car_classifier.txt) and the resizing below come from the dataset's classifier/ folder: after training again, run
 * export_android.py there and copy both new files.
 */
class CarClassifier(assets: AssetManager) : AutoCloseable {
    private val classes = assets.open("car_classifier.txt").bufferedReader().use { it.readLines() }
    private val model = assets.model("car_classifier.tflite")
    private val size = model.getInputTensor(0).shape()[3] // 1, 3, height, width

    /** The picture must be upright and mostly filled by the car. Slow: not on the main thread. */
    fun classify(picture: Bitmap): CarGuess {
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        val input = ByteBuffer.allocateDirect(3 * size * size * 4).order(ByteOrder.nativeOrder())
        input.asFloatBuffer().put(toModelInput(pixels, picture.width, picture.height, size))
        val scores = arrayOf(FloatArray(classes.size))
        model.run(input, scores)
        return carGuess(classes, scores[0])
    }

    override fun close() = model.close()
}

/** What the camera sees inside [area] (pixels of the AR view), upright. Null when this frame has no image. */
fun cutOut(frame: Frame, area: Box): Bitmap? {
    val image = frame.cameraImage() ?: return null
    // shortcut: 90° is how phone cameras are mounted and the app is portrait only; read SENSOR_ORIENTATION for others.
    return image.use {
        val whole = it.toArgbBitmap(90) ?: return@use null
        val box = frame.toImage(area).turnedRight(it.height)
        val left = box.left.roundToInt().coerceIn(0, whole.width - 1)
        val top = box.top.roundToInt().coerceIn(0, whole.height - 1)
        val right = box.right.roundToInt().coerceIn(left + 1, whole.width)
        val bottom = box.bottom.roundToInt().coerceIn(top + 1, whole.height)
        Bitmap.createBitmap(whole, left, top, right - left, bottom - top)
    }
}

/**
 * Exactly what training does: shrink the whole picture smoothly to fit a square and fill the rest with grey.
 * Returns red, then green, then blue, each as 0..1.
 */
internal fun toModelInput(argb: IntArray, w: Int, h: Int, size: Int): FloatArray {
    val out = FloatArray(3 * size * size)
    val grey = floatArrayOf(124f, 116f, 104f)
    for (c in 0..2) out.fill(grey[c] / 255f, c * size * size, (c + 1) * size * size)

    val k = size.toFloat() / max(w, h)
    val nw = (w * k).roundToInt().coerceIn(1, size)
    val nh = (h * k).roundToInt().coerceIn(1, size)
    val left = (size - nw) / 2
    val top = (size - nh) / 2
    val xs = weights(w, nw)
    val ys = weights(h, nh)

    // Shrink the rows first, then the columns.
    val rows = FloatArray(3 * nw * h)
    for (y in 0 until h) for (x in 0 until nw) {
        val (start, f) = xs[x]
        var r = 0f; var g = 0f; var b = 0f
        for (i in f.indices) {
            val p = argb[y * w + start + i]
            r += f[i] * (p shr 16 and 255); g += f[i] * (p shr 8 and 255); b += f[i] * (p and 255)
        }
        val o = 3 * (y * nw + x)
        rows[o] = r; rows[o + 1] = g; rows[o + 2] = b
    }
    for (y in 0 until nh) {
        val (start, f) = ys[y]
        for (x in 0 until nw) for (c in 0..2) {
            var v = 0f
            for (i in f.indices) v += f[i] * rows[3 * ((start + i) * nw + x) + c]
            out[c * size * size + (top + y) * size + left + x] = v / 255f
        }
    }
    return out
}

/** Smooth (antialiased bilinear) resize: which source pixels make up each new pixel. */
private fun weights(from: Int, to: Int): List<Pair<Int, FloatArray>> {
    val scale = from.toFloat() / to
    val reach = max(scale, 1f)
    return List(to) { i ->
        val centre = (i + 0.5f) * scale
        val start = max(0, (centre - reach + 0.5f).toInt())
        val end = min(from, (centre + reach + 0.5f).toInt())
        val f = FloatArray(end - start) { max(0f, 1f - abs((start + it + 0.5f - centre) / reach)) }
        val sum = f.sum()
        for (j in f.indices) f[j] /= sum
        start to f
    }
}
