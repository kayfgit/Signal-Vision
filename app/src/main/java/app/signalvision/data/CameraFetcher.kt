package app.signalvision.data

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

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
class SourceFailure(
    message: String,
    val pauseMs: Long,
    val retrySameServer: Boolean = false,
    /** The server asked us to back off (rate limit / refusal): even a manual retry must wait. */
    val serverAskedToWait: Boolean = false
) : IOException(message) {
    companion object {
        const val SERVER_ERROR_PAUSE_MS = 30_000L
        const val NETWORK_PAUSE_MS = 30_000L
        const val RATE_LIMIT_PAUSE_MS = 90_000L
        const val REFUSED_PAUSE_MS = 30 * 60_000L

        fun forHttpStatus(code: Int, retryAfter: String?): SourceFailure {
            val retryAfterMs = retryAfter?.trim()?.toLongOrNull()?.takeIf { it in 1..3600 }?.times(1000)
            return when (code) {
                429 -> SourceFailure("rate limited (HTTP 429)", retryAfterMs ?: RATE_LIMIT_PAUSE_MS, serverAskedToWait = true)
                403, 406 -> SourceFailure("refused this app (HTTP $code)", REFUSED_PAUSE_MS, serverAskedToWait = true)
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
class CameraFetcher(
    private val sources: List<CameraSource>,
    private val sourceTimeLimitMs: Long = SOURCE_TIME_LIMIT_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private class Pause(val until: Long, val reason: String, val serverAskedToWait: Boolean)

    private val pauses = HashMap<String, Pause>()

    /**
     * @param manual the user tapped retry: sources paused after ordinary errors are asked again,
     *   but a source that rate-limited or refused us still gets its full pause.
     */
    suspend fun fetch(bbox: BBox, manual: Boolean = false): List<Camera> {
        val now = clock()
        val available = synchronized(pauses) {
            sources.filter { src ->
                val p = pauses[src.name]
                p == null || p.until <= now || (manual && !p.serverAskedToWait)
            }
        }
        if (available.isEmpty()) {
            val (wait, reasons) = synchronized(pauses) {
                sources.minOf { pauses[it.name]?.until ?: 0L } - now to
                    sources.mapNotNull { src -> pauses[src.name]?.let { "${src.name}: ${it.reason}" } }
            }
            throw CameraDataException(
                (listOf("All map data servers are paused after errors. Try again in ${formatWait(wait)}.") + reasons)
                    .joinToString("\n")
            )
        }

        val failures = mutableListOf<String>()
        for (source in available) {
            var attempt = 0
            while (true) {
                attempt++
                val failure = try {
                    // Real time (Dispatchers.IO), whatever clock the caller's coroutine runs on.
                    return withContext(Dispatchers.IO) { withTimeout(sourceTimeLimitMs) { source.fetch(bbox) } }
                } catch (e: TimeoutCancellationException) {
                    SourceFailure("no answer within ${sourceTimeLimitMs / 1000} s", SourceFailure.NETWORK_PAUSE_MS)
                } catch (e: SourceFailure) {
                    e
                } catch (e: CameraDataException) {
                    // The server answered, but with an error instead of data: the server itself is unwell.
                    SourceFailure(e.message ?: "server error", SourceFailure.SERVER_ERROR_PAUSE_MS, retrySameServer = true)
                } catch (e: IOException) {
                    SourceFailure(e.message ?: e.javaClass.simpleName, SourceFailure.NETWORK_PAUSE_MS)
                }
                if (failure.retrySameServer && attempt == 1) continue
                val reason = failure.message ?: "failed"
                synchronized(pauses) { pauses[source.name] = Pause(clock() + failure.pauseMs, reason, failure.serverAskedToWait) }
                failures += "${source.name}: $reason"
                break
            }
        }
        throw CameraDataException(failures.joinToString("\n"))
    }

    companion object {
        const val SOURCE_TIME_LIMIT_MS = 35_000L
    }

    private fun formatWait(ms: Long): String {
        val s = ((ms + 999) / 1000).coerceAtLeast(1)
        return if (s < 90) "$s s" else "${(s + 59) / 60} min"
    }
}
