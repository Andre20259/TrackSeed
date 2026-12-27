package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.ui.components.isFar
import ei.ulo.trackseedmobile.ui.components.problemText
import ei.ulo.trackseedmobile.ui.screens.boxNeeded
import org.junit.Assert.assertEquals
import org.junit.Test

class ConeMarkTest {
    private fun cone(state: ConeState, offsetCm: Float? = null) = Cone(0f, 0f, ConeColor.Blue, 1, state, offsetCm)

    @Test
    fun onlyConesThatAreNotRightKeepTheirBox() {
        val good = cone(ConeState.Verified)
        assertEquals(false, boxNeeded(good, null))
        assertEquals(false, boxNeeded(good, good))
        assertEquals(true, boxNeeded(good, cone(ConeState.Placed, 60f))) // somebody moved it
        assertEquals(true, boxNeeded(cone(ConeState.Placed), null))
        assertEquals(true, boxNeeded(cone(ConeState.Planned), good))
    }

    @Test
    fun saysWhatIsWrongWithACone() {
        assertEquals("133 cm off", problemText(cone(ConeState.Placed, 132.6f)))
        assertEquals("Needs blue", problemText(cone(ConeState.WrongColour)))
        assertEquals(null, problemText(cone(ConeState.Verified, 5f)))
    }

    @Test
    fun thePinDoesNotFlickerAroundFourMetres() {
        assertEquals(listOf(false, true, true, false), listOf(3.9f to false, 4.1f to false, 3.9f to true, 3.4f to true).map { isFar(it.first, it.second) })
    }
}
