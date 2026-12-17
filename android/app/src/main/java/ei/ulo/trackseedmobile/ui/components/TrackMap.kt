package ei.ulo.trackseedmobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.Vec2
import kotlin.math.max
import kotlin.math.min

/**
 * Top-down map of a track, north up (cone y points north, screen y points down). With [showState], cones not placed
 * yet are hollow and problems get a red ring. [currentId] is the cone to highlight and [placer] where the phone is.
 */
@Composable
fun TrackMap(
    cones: List<Cone>,
    modifier: Modifier = Modifier,
    showState: Boolean = false,
    currentId: Int? = null,
    placer: Vec2? = null,
    missingColor: Color = MaterialTheme.colorScheme.outline,
    dotSize: Dp = 4.dp,
) {
    val wrongColor = MaterialTheme.colorScheme.error
    val currentColor = MaterialTheme.colorScheme.inversePrimary
    Canvas(modifier) {
        if (cones.isEmpty()) return@Canvas
        val r = dotSize.toPx()
        val pad = r * 3
        val minX = cones.minOf { it.x }
        val maxX = cones.maxOf { it.x }
        val minY = cones.minOf { -it.y }
        val maxY = cones.maxOf { -it.y }
        // max(…, 1f) keeps a straight line of cones (zero height or width) from dividing by zero.
        val scale = min((size.width - 2 * pad) / max(maxX - minX, 1f), (size.height - 2 * pad) / max(maxY - minY, 1f))
        val ox = (size.width - (maxX - minX) * scale) / 2 - minX * scale
        val oy = (size.height - (maxY - minY) * scale) / 2 - minY * scale
        fun at(x: Float, y: Float) = Offset(ox + x * scale, oy - y * scale)
        cones.forEach { cone ->
            val p = at(cone.x, cone.y)
            val radius = r * cone.color.scale
            if (!showState || (cone.state != ConeState.Planned && cone.state != ConeState.Missing)) drawCircle(cone.color.color, radius, p)
            else drawCircle(missingColor, radius * 0.9f, p, style = Stroke(r * 0.4f))
            if (showState && cone.state.problem) drawCircle(wrongColor, r * 3.5f, p, style = Stroke(r * 0.5f))
            if (cone.id == currentId) drawCircle(currentColor, r * 2f, p)
        }
        if (placer != null) {
            drawCircle(Color.White, r * 2f, at(placer.x, placer.y))
            drawCircle(Color.Black, r * 1.2f, at(placer.x, placer.y))
        }
    }
}
