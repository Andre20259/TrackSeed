package ei.ulo.trackseedmobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.Markers
import ei.ulo.trackseedmobile.data.Vec2
import kotlin.math.max
import kotlin.math.min

/**
 * Top-down map of a track, north up (cone y points north, screen y points down). With [showState], cones not placed
 * yet are hollow and problems get a red ring. [currentId] is the cone to highlight [placer] where the phone is and [markers] where A and B go.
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
    markers: Markers? = null,
) {
    val wrongColor = MaterialTheme.colorScheme.error
    val currentColor = MaterialTheme.colorScheme.inversePrimary
    val text = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.inverseOnSurface)
    val labelBox = MaterialTheme.colorScheme.inverseSurface
    Canvas(modifier) {
        if (cones.isEmpty()) return@Canvas
        val r = dotSize.toPx()
        val pad = r * 3
        val signs = listOfNotNull(markers?.a, markers?.b)
        val xs = cones.map { it.x } + signs.map { it.x }
        val ys = cones.map { -it.y } + signs.map { -it.y }
        val minX = xs.min()
        val maxX = xs.max()
        val minY = ys.min()
        val maxY = ys.max()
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
        signs.forEachIndexed { i, m ->
            val letter = text.measure("AB".substring(i, i + 1), label)
            val side = letter.size.height.toFloat()
            val p = at(m.x, m.y)
            drawRect(labelBox, Offset(p.x - side / 2, p.y - side / 2), Size(side, side))
            drawText(letter, topLeft = Offset(p.x - letter.size.width / 2f, p.y - side / 2))
        }
        if (placer != null) {
            drawCircle(Color.White, r * 2f, at(placer.x, placer.y))
            drawCircle(Color.Black, r * 1.2f, at(placer.x, placer.y))
        }
    }
}
