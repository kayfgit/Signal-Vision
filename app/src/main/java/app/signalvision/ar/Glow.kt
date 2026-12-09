package app.signalvision.ar

/**
 * Which surface dots light up. All dots are invisible except those whose expected level is within
 * [FALLOFF_DB] of the strongest dot's: the strongest dot shines brightest and lights up the ones
 * around it, fading out with distance, so the glowing patch itself marks where the signal comes from.
 *
 * Because it works in dB (not metres), the patch grows naturally with distance: a source right next
 * to a wall lights a small, tight spot on it; one behind the wall or across the room lights a wider,
 * softer patch (less certain where exactly). When the signal is the same everywhere, everything
 * known glows evenly: no direction yet, rather than a made-up hotspot.
 *
 * The same formula runs in the dot shader (PointCloudRenderer); this copy is for tests.
 */
object Glow {
    /** How far below the peak a dot can be and still glow, dB. */
    const val FALLOFF_DB = 3f

    /** 0 (invisible) .. 1 (the peak) for a dot at [level] when the strongest dot is at [peak]. */
    fun of(level: Float, peak: Float): Float {
        if (level <= SurfaceCloud.UNKNOWN || peak <= SurfaceCloud.UNKNOWN) return 0f
        val t = (1f - (peak - level) / FALLOFF_DB).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t) // smoothstep: a soft edge instead of a hard ring
    }
}
