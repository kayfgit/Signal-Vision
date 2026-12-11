package app.signalvision.signals

import app.signalvision.data.Geo

/** A tracker that has been near you in several different places. */
data class TrackerAlert(
    /** The signal's id in the live list, so Locate can find it. */
    val id: String,
    /** What it is ("AirTag", "Tile tracker"). */
    val label: String,
    /** How many separate places it was heard in. */
    val places: Int,
    /** The furthest two of those places are apart, in metres. */
    val spanMeters: Double,
    /** From the first sighting to the latest, in ms. */
    val durationMs: Long,
    /** Clock time of the first sighting, for "since 14:05". */
    val firstSeenWallMs: Long
) {
    val minutes get() = (durationMs / 60_000L).toInt()

    /** "at 4 places over 23 min, 1.2 km apart" */
    val summary: String
        get() {
            val span = if (spanMeters >= 1_000) "%.1f km".format(spanMeters / 1_000) else "${(spanMeters / 10).toInt() * 10} m"
            return "at $places places over $minutes min, up to $span apart"
        }
}

/**
 * Spots item trackers (AirTags, SmartTags, Tiles and the like) that keep turning up as you move: a tag
 * that sits still is only heard around its spot, so hearing the same one in several places far apart
 * means it is travelling with you. Fed with tracker sightings and your position; no Android code.
 *
 * A sighting within [placeMeters] of an earlier place counts as that place. An alert needs [minPlaces]
 * places spread over at least [minDurationMs]; a tracker not heard for [forgetMs] starts again. Not
 * thread-safe.
 */
class TrackerWatch(
    private val placeMeters: Double = PLACE_METERS,
    private val minPlaces: Int = MIN_PLACES,
    private val minDurationMs: Long = MIN_DURATION_MS,
    private val forgetMs: Long = FORGET_MS
) {
    private class Place(val lat: Double, val lon: Double)

    private class Track(var label: String, val firstMs: Long, val firstWallMs: Long) {
        val places = ArrayList<Place>()
        var lastMs = firstMs
        var alerted = false
    }

    private val tracks = HashMap<String, Track>()

    /** Trackers you said are yours: never alerted. */
    private val ignored = HashSet<String>()

    /**
     * A sighting of tracker [id] ([label]) while you were at [lat], [lon]; [timeMs] on a steady clock,
     * [wallMs] the clock time. Returns the alert if this sighting is the one that raised it.
     */
    fun offer(id: String, label: String, lat: Double, lon: Double, timeMs: Long, wallMs: Long): TrackerAlert? {
        var t = tracks[id]
        if (t == null || timeMs - t.lastMs > forgetMs) {
            t = Track(label, timeMs, wallMs).also { tracks[id] = it }
        }
        t.label = label
        t.lastMs = maxOf(t.lastMs, timeMs)
        if (t.places.none { Geo.distance(it.lat, it.lon, lat, lon) < placeMeters }) t.places += Place(lat, lon)
        if (t.alerted || id in ignored || !raises(t)) return null
        t.alerted = true
        return alert(id, t)
    }

    /** Every tracker that is following you now (heard within [forgetMs] of [nowMs]), not ignored. */
    fun alerts(nowMs: Long): List<TrackerAlert> =
        tracks.filter { (id, t) -> t.alerted && id !in ignored && nowMs - t.lastMs <= forgetMs }.map { (id, t) -> alert(id, t) }

    /** A tracker you know (your own keys): stop alerting about it. */
    fun ignore(id: String) {
        ignored += id
    }

    fun ignoreAll(ids: Collection<String>) {
        ignored += ids
    }

    private fun raises(t: Track) = t.places.size >= minPlaces && t.lastMs - t.firstMs >= minDurationMs

    private fun alert(id: String, t: Track): TrackerAlert {
        var span = 0.0
        for (i in t.places.indices) {
            for (j in i + 1 until t.places.size) {
                val a = t.places[i]
                val b = t.places[j]
                span = maxOf(span, Geo.distance(a.lat, a.lon, b.lat, b.lon))
            }
        }
        return TrackerAlert(id, t.label, t.places.size, span, t.lastMs - t.firstMs, t.firstWallMs)
    }

    companion object {
        /** Further than a tag is heard (usually well under 100 m), so one still tag is one place. */
        const val PLACE_METERS = 250.0
        const val MIN_PLACES = 3

        /** Long enough that someone walking next to you for a moment doesn't count. */
        const val MIN_DURATION_MS = 10 * 60_000L

        /** A few hours: a tag in a bag you've carried all afternoon still counts. */
        const val FORGET_MS = 4 * 60 * 60_000L
    }
}
