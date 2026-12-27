package ei.ulo.trackseedmobile.data

import android.content.Context
import androidx.core.content.edit

/** What the user changes in Settings (and the placer's name and marker B, asked where they are used). */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("trackseed", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString("server", null) ?: DEFAULT_SERVER
        set(value) = prefs.edit { putString("server", value.trim().trimEnd('/')) }
    var teamToken: String
        get() = prefs.getString("token", null).orEmpty()
        set(value) = prefs.edit { putString("token", value.trim()) }
    var placer: String
        get() = prefs.getString("placer", null).orEmpty()
        set(value) = prefs.edit { putString("placer", value) }
    var toleranceCm: Int
        get() = prefs.getInt("toleranceCm", 25) // requirement R1 of the paper
        set(value) = prefs.edit { putInt("toleranceCm", value) }
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) = prefs.edit { putBoolean("haptics", value) }
    var arrow: Boolean
        get() = prefs.getBoolean("arrow", true)
        set(value) = prefs.edit { putBoolean("arrow", value) }
    var saveImages: Boolean
        get() = prefs.getBoolean("saveImages", true)
        set(value) = prefs.edit { putBoolean("saveImages", value) }

    var detectCones: Boolean
        get() = prefs.getBoolean("detectCones", true)
        set(value) = prefs.edit { putBoolean("detectCones", value) }

    /** Printed width of the markers' black frame, in metres. A wrong value scales the whole track. */
    var markerWidthM: Float
        get() = prefs.getFloat("markerWidthM", MARKER_A3_M)
        set(value) = prefs.edit { putFloat("markerWidthM", value) }

    /**
     * The track's markers, with B where this phone's user put it instead. That lasts until the dashboard moves the
     * markers ([planned] changes). Choices from before the dashboard could do that were made for the default places.
     */
    fun markers(trackId: String, planned: Markers): Markers =
        if (prefs.getString("bfor:$trackId", Markers().toString()) != planned.toString()) planned
        else planned.copy(b = Vec2(prefs.getFloat("bx:$trackId", planned.b.x), prefs.getFloat("by:$trackId", planned.b.y)))

    fun setMarkerB(trackId: String, planned: Markers, at: Vec2) =
        prefs.edit { putString("bfor:$trackId", planned.toString()).putFloat("bx:$trackId", at.x).putFloat("by:$trackId", at.y) }

    companion object {
        // Reaches the PC through "adb reverse tcp:3000 tcp:3000", on the emulator and on a USB phone.
        // (The emulator's 10.0.2.2 alias timed out on the Pixel 9 emulator image.)
        const val DEFAULT_SERVER = "http://127.0.0.1:3000"
        const val MARKER_A3_M = 0.27f
        const val MARKER_A4_M = 0.18f
    }
}
