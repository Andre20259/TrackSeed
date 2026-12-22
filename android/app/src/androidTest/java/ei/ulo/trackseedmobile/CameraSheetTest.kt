package ei.ulo.trackseedmobile

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import ei.ulo.trackseedmobile.ui.components.CameraSheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CameraSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun swipingHidesAndShowsThePanel() {
        var step by mutableStateOf(1)
        var taps = 0
        compose.setContent { CameraSheet(step) { Button(onClick = { taps++ }) { Text("Placed") } } }
        val button = compose.onNodeWithText("Placed")
        button.performClick()

        button.performTouchInput { swipeDown(startY = centerY, endY = centerY + 400) } // also when it starts on a button
        button.assertDoesNotExist()
        compose.onRoot().performTouchInput { swipeUp(startY = 40f, endY = -400f) }
        button.assertIsDisplayed()

        button.performTouchInput { swipeDown(startY = centerY, endY = centerY + 400) }
        button.assertDoesNotExist()
        step = 2
        button.assertIsDisplayed()
        assertEquals(1, taps)
    }
}
