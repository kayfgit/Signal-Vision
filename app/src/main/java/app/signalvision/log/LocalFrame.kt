package app.signalvision.log

import kotlin.math.cos

/**
 * Flat local coordinates in metres around an origin, good enough over a few kilometres:
 * x points east, z points north (y is height, unused on the map).
 */
class LocalFrame(val originLat: Double, val originLon: Double) {
    private val metersPerDegLat = Math.toRadians(1.0) * EARTH_RADIUS_M
    private val metersPerDegLon = metersPerDegLat * cos(Math.toRadians(originLat))

    fun eastOf(lon: Double): Float = ((lon - originLon) * metersPerDegLon).toFloat()

    fun northOf(lat: Double): Float = ((lat - originLat) * metersPerDegLat).toFloat()

    fun lat(north: Float): Double = originLat + north / metersPerDegLat

    fun lon(east: Float): Double = originLon + east / metersPerDegLon

    companion object {
        private const val EARTH_RADIUS_M = 6_371_008.8

        /** A frame centred on the average of the points. */
        fun around(points: List<GeoSample>): LocalFrame = LocalFrame(points.map { it.lat }.average(), points.map { it.lon }.average())
    }
}
