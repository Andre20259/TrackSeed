package ei.ulo.trackseedmobile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import ei.ulo.trackseedmobile.ar.Marker
import ei.ulo.trackseedmobile.ui.components.CameraSheet
import ei.ulo.trackseedmobile.ui.screens.ScanMarkers
import ei.ulo.trackseedmobile.ui.theme.TrackSeedMobileTheme
import org.junit.Rule
import org.junit.Test

class ScanMarkersTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theMarkersCanBeScannedInAnyOrder() {
        var scanned by mutableStateOf(emptyMap<Marker, Float>())
        compose.setContent { TrackSeedMobileTheme(darkTheme = true) { CameraSheet("scan") { ScanMarkers(scanned) } } }
        compose.onNodeWithText("Scan markers A and B").assertIsDisplayed()
        scanned = mapOf(Marker.B to 1f)
        compose.onNodeWithText("Scanned").assertIsDisplayed()
        scanned = mapOf(Marker.B to 1f, Marker.A to 0.5f)
        compose.onNodeWithText("Hold still…").assertIsDisplayed()
    }
}
