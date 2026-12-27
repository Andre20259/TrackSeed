package ei.ulo.trackseedmobile.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.Vec2
import ei.ulo.trackseedmobile.ui.theme.DetectionGreen
import com.google.android.filament.MaterialInstance
import io.github.sceneview.SceneScope
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Colours of the marks. Unlit, so they are as bright in the shade as in the sun. */
class MarkPaints(materials: MaterialLoader) {
    val white = materials.createUnlitColorInstance(Color.White)
    val good = materials.createUnlitColorInstance(DetectionGreen)
    val bad = materials.createUnlitColorInstance(Color.Red)
    val planned = ConeColor.entries.associateWith { materials.createUnlitColorInstance(it.color) }
    val ghost = ConeColor.entries.associateWith { materials.createColorInstance(it.color.copy(alpha = 0.4f)) }
}

/** Whether the target needs its pin. The gap between the two distances stops it from flickering at the border. */
fun isFar(distanceM: Float, was: Boolean) = distanceM > if (was) 3.5f else 4f

/** What to say at the right place of a cone that is wrong. */
fun problemText(cone: Cone) = when (cone.state) {
    ConeState.Placed -> "${cone.offsetCm?.roundToInt()} cm off"
    ConeState.WrongColour -> "Needs ${cone.color.label.lowercase()}"
    else -> null
}

/**
 * What the camera shows at a cone's planned place [at] ([toCamera] is the way from there to the phone, both on the
 * ground): a ring around the base, which leaves the real cone visible.
 *
 * The [target] has a white ring and, from far, a pin above it. With [ghost] it also shows the cone that goes there.
 */
@Composable
fun SceneScope.ConeMark(cone: Cone, at: Position, toCamera: Vec2, target: Boolean, ghost: Boolean, paints: MarkPaints, camera: () -> Position) {
    val radius = cone.color.baseM * 0.72f // just outside the corners of the square base
    val distance = toCamera.length
    val problem = problemText(cone)
    Node(position = at) {
        when {
            target -> {
                Ring(radius, 0.012f, paints.white)
                Dot(paints.white)
                if (ghost) ConeNode(cone.color.baseM * 0.4f, cone.color.heightM, Position(y = cone.color.heightM / 2), materialInstance = paints.ghost.getValue(cone.color))
                val last = remember(cone.id) { booleanArrayOf(false) }
                last[0] = isFar(distance, last[0])
                if (last[0]) Pin(cone.color, (distance / 4).coerceIn(1f, 3f), paints, camera)
            }
            problem != null -> {
                // The wrong colour stands here; a cone too far away left this place empty.
                val here = cone.state == ConeState.WrongColour
                if (here) FrontArc(radius, toCamera, paints.bad) else {
                    Ring(radius, 0.012f, paints.bad)
                    Dot(paints.bad)
                }
                val size = (distance / 2).coerceIn(1f, 4f)
                TextNode(
                    problem, fontSize = 54f, backgroundColor = 0xE6B00020.toInt(), widthMeters = 0.24f, heightMeters = 0.06f,
                    position = Position(y = 0.03f * size + if (here) cone.color.heightM + 0.04f else 0.1f), scale = Scale(size), cameraPositionProvider = camera,
                )
            }
            cone.state == ConeState.Verified -> FrontArc(radius, toCamera, paints.good)
            else -> Ring(radius * 0.8f, 0.007f, paints.planned.getValue(cone.color))
        }
    }
}

@Composable
private fun SceneScope.Ring(radius: Float, thick: Float, paint: MaterialInstance) =
    TubeNode(remember(radius) { arc(radius, 360).dropLast(1) }, thick, closed = true, materialInstance = paint, scale = FLAT)

/** Only the half of the ring nearest the phone: the other half would be drawn over the real cone. */
@Composable
private fun SceneScope.FrontArc(radius: Float, toCamera: Vec2, paint: MaterialInstance) {
    val turn = atan2(toCamera.x, -toCamera.y) * 180f / PI.toFloat()
    TubeNode(remember(radius) { arc(radius, 180) }, 0.01f, materialInstance = paint, rotation = Rotation(y = turn), scale = FLAT)
}

@Composable
private fun SceneScope.Dot(paint: MaterialInstance) =
    CylinderNode(0.025f, 0.004f, Position(y = 0.002f), materialInstance = paint)

/** A pole with a head in the cone's colour, larger the farther away it is. */
@Composable
private fun SceneScope.Pin(color: ConeColor, size: Float, paints: MarkPaints, camera: () -> Position) {
    CylinderNode(0.006f, 0.5f, Position(y = 0.25f), materialInstance = paints.white, scale = Scale(size))
    BillboardNode(remember(color) { pinHead(color) }, 0.16f, 0.16f, Position(y = 0.57f * size), Scale(size), camera)
}

private fun pinHead(color: ConeColor): Bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    with(Canvas(it)) {
        drawCircle(64f, 64f, 62f, paint.apply { this.color = android.graphics.Color.WHITE })
        drawCircle(64f, 64f, 48f, paint.apply { this.color = color.color.toArgb() })
    }
}

private val FLAT = Scale(1f, 0.2f, 1f)

/** Points on the ground around the middle, [degrees] long and centred on +z. */
private fun arc(radius: Float, degrees: Int): List<Position> = List(degrees / 10 + 1) {
    val a = (it * 10 - degrees / 2) * PI.toFloat() / 180f
    Position(radius * sin(a), 0f, radius * cos(a))
}
