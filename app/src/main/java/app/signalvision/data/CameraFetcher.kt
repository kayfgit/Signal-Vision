package app.signalvision.data

import java.io.IOException

class CameraDataException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** One place camera data can come from (an Overpass server, the QLever endpoint, ...). */
interface CameraSource {
    /** Short label shown in error messages, e.g. the host name. */
    val name: String

    /**
     * Returns cameras inside [bbox].
     * Throws [SourceFailure] for a failure with a known pause, [CameraDataException] when the server
     * answered but its answer was an error, or any other [IOException] for network problems.
     */
    suspend fun fetch(bbox: BBox): List<Camera>
}

/** A failed request, with how long the source should be left alone afterwards. */
class SourceFailure(message: String, val pauseMs: Long, val retrySameServer: Boolean = false) : IOException(message) {
    companion object {
        const val SERVER_ERROR_PAUSE_MS = 30_000L
        const val NETWORK_PAUSE_MS = 30_000L
        const val RATE_LIMIT_PAUSE_MS = 90_000L
        const val REFUSED_PAUSE_MS = 30 * 60_000L

        fun forHttpStatus(code: Int, retryAfter: String?): SourceFailure {
            val retryAfterMs = retryAfter?.trim()?.toLongOrNull()?.takeIf { it in 1..3600 }?.times(1000)
            return when (code) {
                429 -> SourceFailure("rate limited (HTTP 429)", retryAfterMs ?: RATE_LIMIT_PAUSE_MS)
                403, 406 -> SourceFailure("refused this app (HTTP $code)", REFUSED_PAUSE_MS)
                504 -> SourceFailure("server busy (HTTP 504)", retryAfterMs ?: SERVER_ERROR_PAUSE_MS)
                in 500..599 -> SourceFailure("server error (HTTP $code)", retryAfterMs ?: SERVER_ERROR_PAUSE_MS)
                else -> SourceFailure("HTTP $code", SERVER_ERROR_PAUSE_MS)
            }
        }
    }
}

/**
 * Asks each [CameraSource] in turn until one answers.
 *
 * Public OSM services are shared and often overloaded, so this is deliberately polite:
 * - every source's failure is reported, not just the last one;
 * - a source that failed is paused (longer when rate limited or refused) and skipped until the
 *   pause ends, so panning the map after an error doesn't hammer anyone;
 * - a server-side error (an error page instead of data) gets one immediate retry on the same
 *   source, because load-balanced instances may route the retry to a healthy worker.
 */
class CameraFetcher(private val sources: List<CameraSource>, private val clock: () -> Long = System::currentTimeMillis) {
    private val pausedUntil = HashMap<String, Long>()

    suspend fun fetch(bbox: BBox): List<Camera> {
        val now = clock()
        val available = synchronized(pausedUntil) { sources.filter { (pausedUntil[it.name] ?: 0L) <= now } }
        if (available.isEmpty()) {
            val wait = synchronized(pausedUntil) { sources.minOf { pausedUntil[it.name] ?: 0L } } - now
            throw CameraDataException("All map data servers are paused after errors. Try again in ${formatWait(wait)}.")
        }

        val failures = mutableListOf<String>()
        for (source in available) {
            var attempt = 0
            while (true) {
                attempt++
                val failure = try {
                    return source.fetch(bbox)
                } catch (e: SourceFailure) {
                    e
                } catch (e: CameraDataException) {
                    // The server answered, but with an error instead of data: the server itself is unwell.
                    SourceFailure(e.message ?: "server error", SourceFailure.SERVER_ERROR_PAUSE_MS, retrySameServer = true)
                } catch (e: IOException) {
                    SourceFailure(e.message ?: e.javaClass.simpleName, SourceFailure.NETWORK_PAUSE_MS)
                }
                if (failure.retrySameServer && attempt == 1) continue
                synchronized(pausedUntil) { pausedUntil[source.name] = clock() + failure.pauseMs }
                failures += "${source.name}: ${failure.message}"
                break
            }
        }
        throw CameraDataException(failures.joinToString("\n"))
    }

    private fun formatWait(ms: Long): String {
        val s = ((ms + 999) / 1000).coerceAtLeast(1)
        return if (s < 90) "$s s" else "${(s + 59) / 60} min"
    }
}
