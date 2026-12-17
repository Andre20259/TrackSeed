package ei.ulo.trackseedmobile

import android.app.Application
import ei.ulo.trackseedmobile.data.Api
import ei.ulo.trackseedmobile.data.AppSettings
import ei.ulo.trackseedmobile.data.Dataset
import ei.ulo.trackseedmobile.data.LiveSession
import ei.ulo.trackseedmobile.data.TrackRepository
import java.io.File

/** One of each for the whole process, so rotating the phone never opens a second connection. */
class TrackSeedApplication : Application() {
    val settings by lazy { AppSettings(this) }
    private val api by lazy { Api({ settings.serverUrl }, { settings.teamToken }) }
    val tracks by lazy { TrackRepository(File(filesDir, "tracks"), api) }
    val live by lazy { LiveSession(File(filesDir, "session"), api) }
    val dataset by lazy { Dataset(File(filesDir, "dataset")) }

    override fun onCreate() {
        super.onCreate()
        live.start() // sends what was left in the queue last time
    }
}
