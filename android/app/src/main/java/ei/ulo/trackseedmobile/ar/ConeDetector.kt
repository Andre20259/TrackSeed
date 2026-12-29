package ei.ulo.trackseedmobile.ar

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.Vec2
import io.github.sceneview.ar.arcore.cameraImage
import io.github.sceneview.ar.arcore.toArgbBitmap
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * A cone the model sees. [box] is in pixels of the image it was found in, or of the screen in [ConeDetector.seen].
 * [at] is where it stands on the track, when that can be measured, and [coneId] the planned cone it must be.
 */
data class Detection(val color: ConeColor, val score: Float, val box: Box, val at: Vec2? = null, val coneId: Int? = null)

private const val INPUT = 640
private const val ROWS = 1000
private const val MIN_SCORE = 0.4f

/** Finds cones in the camera image with the YOLO model in assets/cones.tflite, up to five times a second. */
class ConeDetector(private val assets: AssetManager) : AutoCloseable {
    /** The cones in the last image, with boxes in pixels of the AR view. */
    var seen by mutableStateOf<List<Detection>>(emptyList())
        private set

    /** The planned cones where a cone stands still in front of the camera, by id. */
    var spots by mutableStateOf<Map<Int, Spot>>(emptyMap())
        private set

    /** How long the last image took, from camera image to boxes. */
    var millis by mutableStateOf<Long?>(null)
        private set
    var failure by mutableStateOf<String?>(null)
        private set

    private class Found(val cones: List<Detection>, val time: Long, val millis: Long)

    private val spotter = ConeSpotter()
    private val worker = Executors.newSingleThreadExecutor()
    private var model: Interpreter? = null // only used on the worker
    private var lastStart = 0L
    private var closed = false

    @Volatile private var busy = false
    @Volatile private var found: Found? = null

    /**
     * Shows what was found in an earlier frame and, when the model is free, starts on this one. [view] is the camera
     * in this frame, null while the track is not aligned.
     */
    fun onFrame(frame: Frame, plan: List<Cone>, view: () -> GroundView?) {
        if (failure != null) {
            seen = emptyList()
            spots = emptyMap()
            return
        }
        found?.let {
            found = null
            seen = spotter.add(it.cones, plan, it.time).map { c -> c.copy(box = frame.toView(c.box)) }
            spots = spotter.steady()
            millis = it.millis
        }
        if (closed || busy || frame.timestamp - lastStart < 200_000_000) return
        val image = frame.cameraImage() ?: return // the next frame will have one
        val time = frame.timestamp
        val from = view() // now: the phone will have moved when the model is done
        lastStart = time
        busy = true
        worker.execute {
            try {
                val start = System.nanoTime()
                val width = image.width
                val height = image.height
                // shortcut: 90° is how phone cameras are mounted and the app is portrait only; read SENSOR_ORIENTATION for others.
                val upright = image.use { it.toArgbBitmap(90) }
                if (upright != null) {
                    val cones = detect(upright).map {
                        val box = it.box.turnedLeft(height)
                        it.copy(box = box, at = from?.standing(box, width, height, it.color))
                    }
                    upright.recycle()
                    found = Found(cones, time, (System.nanoTime() - start) / 1_000_000)
                }
            } catch (e: Throwable) { // also a missing native library: placing cones must go on without the model
                failure = "Cone detection stopped: ${e.message ?: e}"
            } finally {
                busy = false
            }
        }
    }

    private val pixels = IntArray(INPUT * INPUT)
    private val channels = FloatArray(3 * INPUT * INPUT)
    private val input = ByteBuffer.allocateDirect(3 * INPUT * INPUT * 4).order(ByteOrder.nativeOrder())
    private val output = ByteBuffer.allocateDirect(ROWS * 6 * 4).order(ByteOrder.nativeOrder())

    /** The cones in an upright picture. Call from one thread only. */
    internal fun detect(picture: Bitmap): List<Detection> {
        val run = model ?: assets.model("cones.tflite").also { model = it }
        // As in training: the whole picture in a square, with grey bars where it does not fit.
        val fit = Fit(picture.width, picture.height)
        val square = Bitmap.createBitmap(INPUT, INPUT, Bitmap.Config.ARGB_8888)
        Canvas(square).apply {
            drawColor(Color.rgb(114, 114, 114))
            drawBitmap(picture, null, RectF(fit.dx, fit.dy, INPUT - fit.dx, INPUT - fit.dy), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        square.getPixels(pixels, 0, INPUT, 0, 0, INPUT, INPUT)
        square.recycle()
        // The model takes all red values first, then green, then blue.
        for (i in pixels.indices) {
            val p = pixels[i]
            channels[i] = (p shr 16 and 0xFF) / 255f
            channels[i + pixels.size] = (p shr 8 and 0xFF) / 255f
            channels[i + 2 * pixels.size] = (p and 0xFF) / 255f
        }
        input.rewind()
        input.asFloatBuffer().put(channels)
        output.rewind()
        run.run(input, output)
        output.rewind()
        return readDetections(FloatArray(ROWS * 6).also { output.asFloatBuffer().get(it) }, fit)
    }

    override fun close() {
        closed = true
        worker.execute { model?.close() } // after the image it may still be working on
        worker.shutdown()
    }
}

/** The TFLite model in the asset called [name]. */
internal fun AssetManager.model(name: String): Interpreter {
    val file = openFd(name).use { fd ->
        fd.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
    }
    return Interpreter(file, Interpreter.Options().setNumThreads(4))
}

/** How a picture of [width] x [height] lies in the model's square input. */
internal class Fit(val width: Int, val height: Int) {
    val scale = INPUT.toFloat() / max(width, height)
    val dx = (INPUT - width * scale) / 2
    val dy = (INPUT - height * scale) / 2
}

/** Reads the model's rows of left, top, right, bottom, score, class, and gives the boxes in pixels of the picture. */
internal fun readDetections(rows: FloatArray, fit: Fit): List<Detection> {
    val all = (rows.indices step 6).filter { rows[it + 4] >= MIN_SCORE }.sortedByDescending { rows[it + 4] }.map { i ->
        fun x(v: Float) = ((v - fit.dx) / fit.scale).coerceIn(0f, fit.width.toFloat())
        fun y(v: Float) = ((v - fit.dy) / fit.scale).coerceIn(0f, fit.height.toFloat())
        // The model was trained with the classes in the order of ConeColor.
        Detection(ConeColor.entries[rows[i + 5].toInt()], rows[i + 4], Box(x(rows[i]), y(rows[i + 1]), x(rows[i + 2]), y(rows[i + 3])))
    }
    // The model sometimes gives one cone two colours: keep the surest.
    return all.fold(emptyList()) { kept, d -> if (kept.any { it.box.overlap(d.box) > 0.6f }) kept else kept + d }
}

/** The area two boxes share, as a part of the area they cover together. */
private fun Box.overlap(o: Box): Float {
    val w = min(right, o.right) - max(left, o.left)
    val h = min(bottom, o.bottom) - max(top, o.top)
    if (w <= 0 || h <= 0) return 0f
    return w * h / ((right - left) * (bottom - top) + (o.right - o.left) * (o.bottom - o.top) - w * h)
}

/** From pixels of the camera image to pixels of the AR view, which shows a cut-out of it. */
private fun Frame.toView(box: Box) = convert(box, Coordinates2d.IMAGE_PIXELS, Coordinates2d.VIEW)

/** Undoes [toView]. */
internal fun Frame.toImage(box: Box) = convert(box, Coordinates2d.VIEW, Coordinates2d.IMAGE_PIXELS)

private fun Frame.convert(box: Box, from: Coordinates2d, to: Coordinates2d): Box {
    val p = FloatArray(4)
    transformCoordinates2d(from, floatArrayOf(box.left, box.top, box.right, box.bottom), to, p)
    return Box(min(p[0], p[2]), min(p[1], p[3]), max(p[0], p[2]), max(p[1], p[3]))
}
