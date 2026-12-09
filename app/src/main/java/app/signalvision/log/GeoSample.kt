package app.signalvision.log

/** One logged reading of one signal: where the phone was (GPS) and how strong the signal was. */
data class GeoSample(val lat: Double, val lon: Double, val rssi: Int, val accuracyM: Float = 0f, val timeMs: Long = 0L)

/** A small patch of ground and the average signal measured in it, for the map and for locating sources. */
data class HeatCell(val lat: Double, val lon: Double, val rssi: Int, val samples: Int)
