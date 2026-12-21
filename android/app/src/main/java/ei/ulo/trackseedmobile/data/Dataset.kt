package ei.ulo.trackseedmobile.data

import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A box in an image, in pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** The same box after turning the image 90° clockwise; [height] is the image's height before turning. */
    fun turnedRight(height: Int) = Box(height - bottom, left, height - top, right)

    /** Undoes [turnedRight]. */
    fun turnedLeft(height: Int) = Box(top, height - right, bottom, height - left)
}

/**
 * Pictures of confirmed cones for training the cone model later: a JPEG and, next to it, a YOLO label file with
 * "class centreX centreY width height", sizes from 0 to 1. They stay on the phone until exported.
 */
class Dataset(private val dir: File) {
    init { dir.mkdirs() }

    fun add(name: String, jpeg: ByteArray, width: Int, height: Int, color: ConeColor, box: Box) {
        File(dir, "$name.jpg").writeBytes(jpeg)
        File(dir, "$name.txt").writeText(label(width, height, color, box))
    }

    val count: Int get() = dir.list { _, f -> f.endsWith(".jpg") }.orEmpty().size
    val bytes: Long get() = dir.listFiles().orEmpty().sumOf { it.length() }

    fun export(to: OutputStream) = ZipOutputStream(to).use { zip ->
        zip.putNextEntry(ZipEntry("classes.txt"))
        zip.write(ConeColor.entries.joinToString("\n") { it.wire }.toByteArray())
        zip.putNextEntry(ZipEntry("README.txt"))
        zip.write(README.toByteArray())
        dir.listFiles().orEmpty().sorted().forEach { f ->
            zip.putNextEntry(ZipEntry("cones/${f.name}"))
            f.inputStream().use { it.copyTo(zip) }
        }
    }

    fun clear() = dir.listFiles().orEmpty().forEach { it.delete() }

    companion object {
        fun label(width: Int, height: Int, color: ConeColor, box: Box): String = String.format(
            Locale.US, "%d %.5f %.5f %.5f %.5f\n", color.ordinal,
            (box.left + box.right) / 2 / width, (box.top + box.bottom) / 2 / height,
            (box.right - box.left) / width, (box.bottom - box.top) / height,
        )

        private const val README =
            "Cone pictures from TrackSeed, in YOLO format.\n\n" +
                "Only the cone being confirmed is labelled: other cones in the same picture have no box, so label them or\n" +
                "crop to the box before training a detector. Boxes are computed from the AR position and the cone's real\n" +
                "size, not drawn by hand: check a sample of them first.\n"
    }
}
