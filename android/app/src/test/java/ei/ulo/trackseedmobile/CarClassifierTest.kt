package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.ar.carGuess
import ei.ulo.trackseedmobile.ar.toModelInput
import org.junit.Assert.assertEquals
import org.junit.Test

class CarClassifierTest {
    @Test
    fun unsureAnswersAndOtherCarsGetNoName() {
        val classes = listOf("T24", "T26", "other")
        assertEquals("T26", carGuess(classes, floatArrayOf(0.3f, 0.6f, 0.1f)).name)
        assertEquals(null, carGuess(classes, floatArrayOf(0.35f, 0.59f, 0.06f)).name)
        assertEquals(null, carGuess(classes, floatArrayOf(0f, 0.1f, 0.9f)).name)
    }

    @Test
    fun aWidePictureGetsGreyBarsAndKeepsItsColours() {
        // 8 x 4 orange pixels become 4 x 2 in the middle of a 4 x 4 square.
        val out = toModelInput(IntArray(32) { 0xFFFF8000.toInt() }, 8, 4, 4)
        fun column(channel: Int) = List(4) { y -> (out[channel * 16 + y * 4 + 1] * 255).toInt() }
        assertEquals(listOf(listOf(124, 255, 255, 124), listOf(116, 128, 128, 116), listOf(104, 0, 0, 104)), (0..2).map(::column))
    }
}
