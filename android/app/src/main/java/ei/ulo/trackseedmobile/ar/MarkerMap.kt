package ei.ulo.trackseedmobile.ar

import ei.ulo.trackseedmobile.data.Alignment
import ei.ulo.trackseedmobile.data.Markers
import ei.ulo.trackseedmobile.data.Vec2

/** A and B align the track and lie at known points. The others lie anywhere: the app remembers where it first saw them. */
enum class Marker { A, B, C, D, E, F, G, H }

/** A marker as ARCore sees it: its place on the ground and the height of the ground there. */
internal data class Seen(val at: Vec2, val height: Float)

/** The middle of several looks at one marker, or null while they do not agree, e.g. because the phone moves too fast. */
internal fun steady(looks: List<Seen>): Seen? {
    fun middle(of: (Seen) -> Float) = looks.map(of).sorted()[looks.size / 2]
    val seen = Seen(Vec2(middle { it.at.x }, middle { it.at.y }), middle { it.height })
    return seen.takeIf { looks.count { (it.at - seen.at).length <= 0.02f } >= looks.size * 0.8f }
}

/** What came of the last good look at a marker; [meters] is how far it was from where it should be. */
data class MarkerNote(val marker: Marker, val result: Result, val meters: Float = 0f) {
    /** The look confirmed or corrected the position. */
    val used get() = result == Result.Saved || result == Result.Corrected

    enum class Result { Saved, Corrected, TooFarOff, NotSaved }
}

/** Where the markers lie on the track, and what seeing one says about the drift. */
class MarkerMap(planned: Markers) {
    private val places = mutableMapOf(Marker.A to planned.a, Marker.B to planned.b)

    /** The marker the track was last corrected with. */
    var last = Marker.A
        private set

    fun place(marker: Marker) = places[marker]

    /** Both A and B were just scanned, [marker] as the last. */
    fun startAt(marker: Marker) {
        last = marker
    }

    /**
     * A good look at [marker], at [ground]. Gives the corrected alignment, or null when the look can't be used.
     * [walkedM] is the distance walked since the last one, [lost] whether ARCore lost its position since then, and
     * [force] accepts any distance, because the placer asked for it.
     */
    fun look(marker: Marker, ground: Vec2, alignment: Alignment, walkedM: Float, lost: Boolean, force: Boolean): Pair<Alignment?, MarkerNote> {
        val place = places[marker]
        if (place == null) {
            // Remembering it now would keep the drift of a long walk as if it were right.
            if (lost || walkedM > MAX_WALK_M) return null to MarkerNote(marker, MarkerNote.Result.NotSaved, walkedM)
            places[marker] = alignment.toTrack(ground)
            last = marker
            return alignment to MarkerNote(marker, MarkerNote.Result.Saved)
        }
        val off = (alignment.toGround(place) - ground).length
        // Rather a marker that was moved than drift.
        if (off > MAX_DRIFT_M && !force) return null to MarkerNote(marker, MarkerNote.Result.TooFarOff, off)
        val new = if (off < MIN_DRIFT_M) alignment else alignment.corrected(place, ground, places.getValue(last), walkedM)
        last = marker
        return new to MarkerNote(marker, MarkerNote.Result.Corrected, off)
    }

    private companion object {
        const val MAX_WALK_M = 10f
        const val MAX_DRIFT_M = 1f
        const val MIN_DRIFT_M = 0.02f // measuring noise: correcting it would only make the cones shake
    }
}
