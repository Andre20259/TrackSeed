package ei.ulo.trackseedmobile

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import ei.ulo.trackseedmobile.ar.CarClassifier
import ei.ulo.trackseedmobile.ar.CarGuess
import ei.ulo.trackseedmobile.ui.screens.CarDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CarStepTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun whenNotSureThePlacerHasToChoose() {
        var finished: String? = null
        compose.setContent { CarDialog(CarGuess(null, 0.4f), missing = 0, onBack = {}) { finished = it } }
        compose.onNodeWithText("Not sure").assertIsDisplayed()
        compose.onNodeWithText("Finish").assertIsNotEnabled()
        compose.onNodeWithText("T24").performClick()
        compose.onNodeWithText("Finish").performClick()
        assertEquals("T24", finished)
    }

    @Test
    fun theCarTheCameraSeesIsChosenAlready() {
        var finished: String? = null
        compose.setContent { CarDialog(CarGuess("T14", 0.9f), missing = 3, onBack = {}) { finished = it } }
        compose.onNodeWithText("T14").assertIsSelected()
        compose.onNodeWithText("Finish").performClick()
        assertEquals("T14", finished)
    }

    @Test
    fun theModelInTheAppRunsAndSeesNoCarInAnEmptyPicture() {
        val picture = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF808080.toInt()) }
        CarClassifier(InstrumentationRegistry.getInstrumentation().targetContext.assets).use { assertEquals(null, it.classify(picture).name) }
    }
}
