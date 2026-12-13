package app.signalvision.data

import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Camera data for the areas the user has looked at.
 *
 * The world is split into a fixed grid of cells ([CELL_DEG] degrees). When the map view needs
 * cells that were never fetched (or are stale), one Overpass request covers all of them.
 * Everything is kept in a JSON file on the device so known areas also work offline.
 * Nothing is uploaded anywhere: the only network traffic is the bounding-box query.
 *
 * Zoomed out, the [overview] fills in: camera counts for the whole world (one small request a week),
 * and, where the view holds at most [LIGHT_MAX] cameras, all of them with just the tags needed to draw
 * them, in [REGION_DEG] squares. A whole country like Brazil (~16 000 cameras) loads in one go.
 */
class CameraRepository(
    private val client: CameraFetcher,
    private val cacheFile: File?,
    private val overview: OverviewSource? = null,
    private val overviewFile: File? = null,
    private val clock: () -> Long = System::currentTimeMillis
) {
    sealed interface LoadResult {
        data object UpToDate : LoadResult
        data class Loaded(val count: Int) : LoadResult
        data object AreaTooLarge : LoadResult
    }

    sealed interface OverviewResult {
        data object UpToDate : OverviewResult
        data class Loaded(val count: Int) : OverviewResult

        /** More cameras in view than the map loads at once: only the counts show. */
        data class TooMany(val estimate: Long) : OverviewResult

        /** No overview source, or it failed recently (see the message). */
        data class Unavailable(val message: String?) : OverviewResult
    }

    private val mutex = Mutex()
    private val overviewMutex = Mutex()
    private val fetchedCells = HashMap<Long, Long>() // cell key -> fetch time (ms)
    private var detailed: Map<String, Camera> = emptyMap()
    private var lightCameras: Map<String, Camera> = emptyMap()
    private val fetchedRegions = HashMap<Long, Long>() // region key -> fetch time (ms)
    private var overviewPausedUntil = 0L
    private var overviewProblem: String? = null
    private val _cameras = MutableStateFlow<Map<String, Camera>>(emptyMap())

    /** Every known camera: the detailed ones, and the overview's light ones where nothing detailed is loaded. */
    val cameras: StateFlow<Map<String, Camera>> = _cameras.asStateFlow()

    private val _counts = MutableStateFlow<CountGrid?>(null)

    /** Cameras per square of the world, once fetched. */
    val counts: StateFlow<CountGrid?> = _counts.asStateFlow()

    private val _loadedRegions = MutableStateFlow<Set<Long>>(emptySet())

    /** The [REGION_DEG] squares whose cameras are loaded (light or better). */
    val loadedRegions: StateFlow<Set<Long>> = _loadedRegions.asStateFlow()

    @Synchronized
    private fun publish() {
        _cameras.value = if (lightCameras.isEmpty()) detailed else lightCameras + detailed
    }

    private var restored = false

    /** Loads the on-device cache once. Safe to call repeatedly. */
    suspend fun restore() {
        mutex.withLock { restoreLocked() }
        overviewMutex.withLock { restoreOverviewLocked() }
    }

    /**
     * Makes sure cameras for [bbox] are loaded. Fetches only the missing or stale part.
     * @param force refetch even if the cells are fresh (the user tapped retry/rescan).
     * @throws CameraDataException when no server could answer.
     */
    suspend fun ensureLoaded(bbox: BBox, force: Boolean = false): LoadResult = mutex.withLock {
        restoreLocked()
        val now = clock()
        val cells = cellRange(bbox)
        if (cells.count > MAX_CELLS_PER_REQUEST) return LoadResult.AreaTooLarge

        val missing = cells.keys().filter { key ->
            force || (fetchedCells[key]?.let { now - it > STALE_AFTER_MS } ?: true)
        }
        if (missing.isEmpty()) return LoadResult.UpToDate

        // One request for the rectangle around all missing cells.
        val range = CellRange(
            missing.minOf { latIndex(it) },
            missing.maxOf { latIndex(it) },
            missing.minOf { lonIndex(it) },
            missing.maxOf { lonIndex(it) }
        )
        val box = range.bbox()
        val fresh = client.fetch(box, manual = force)

        val updated = HashMap(detailed)
        updated.values.removeAll { box.contains(it.lat, it.lon) }
        fresh.forEach { updated[it.id] = it }
        range.keys().forEach { fetchedCells[it] = now }
        detailed = updated
        publish()
        persist()
        LoadResult.Loaded(fresh.size)
    }

    /** True if every cell of [bbox] has been fetched at some point (fresh or not). */
    fun isCovered(bbox: BBox): Boolean {
        val range = cellRange(bbox)
        return range.count <= MAX_CELLS_PER_REQUEST && range.keys().all { it in fetchedCells }
    }

    suspend fun clear() {
        mutex.withLock {
            fetchedCells.clear()
            detailed = emptyMap()
            publish()
            withContext(Dispatchers.IO) { cacheFile?.delete() }
        }
        overviewMutex.withLock {
            fetchedRegions.clear()
            lightCameras = emptyMap()
            _counts.value = null
            _loadedRegions.value = emptySet()
            publish()
            withContext(Dispatchers.IO) { overviewFile?.delete() }
        }
    }

    // ---- overview (zoomed out) ----

    /**
     * Makes sure the zoomed-out view of [bbox] is loaded: the world's counts, and the cameras themselves
     * where there are at most [LIGHT_MAX] of them. Never throws for a server problem: the source is left
     * alone for a while ([Unavailable][OverviewResult.Unavailable]) and the map keeps what it has.
     */
    suspend fun ensureOverview(bbox: BBox, force: Boolean = false): OverviewResult = overviewMutex.withLock {
        restoreOverviewLocked()
        val src = overview ?: return OverviewResult.Unavailable(null)
        val now = clock()
        if (now < overviewPausedUntil && !force) return OverviewResult.Unavailable(overviewProblem)
        try {
            var grid = _counts.value
            if (grid == null || now - grid.fetchedAt > STALE_AFTER_MS) {
                grid = CountGrid(offMain { src.fetchCounts() }, now)
                _counts.value = grid
                persistOverview()
            }
            val estimate = grid.estimate(bbox)
            if (estimate > LIGHT_MAX) return OverviewResult.TooMany(estimate)

            val regions = regionRange(bbox)
            val missing = regions.keys().filter { key -> force || (fetchedRegions[key]?.let { now - it > STALE_AFTER_MS } ?: true) }
            if (missing.isEmpty()) return OverviewResult.UpToDate
            // Squares the counts say are empty (sea, mostly) need no request.
            val (empty, wanted) = missing.partition { regionEstimate(grid, it) == 0L }
            empty.forEach { fetchedRegions[it] = now }
            if (wanted.isEmpty()) {
                _loadedRegions.value = fetchedRegions.keys.toSet()
                persistOverview()
                return OverviewResult.UpToDate
            }
            val range = CellRange(
                wanted.minOf { latIndex(it) },
                wanted.maxOf { latIndex(it) },
                wanted.minOf { lonIndex(it) },
                wanted.maxOf { lonIndex(it) }
            )
            val box = range.regionBox()
            val inBox = grid.estimate(box.shrunk())
            if (inBox > LIGHT_MAX) return OverviewResult.TooMany(inBox)

            val fresh = offMain { src.fetchLight(box) }
            val updated = withContext(Dispatchers.Default) {
                HashMap(lightCameras).also { m ->
                    m.values.removeAll { box.contains(it.lat, it.lon) }
                    fresh.forEach { m[it.id] = it }
                }
            }
            range.keys().forEach { fetchedRegions[it] = now }
            lightCameras = updated
            _loadedRegions.value = fetchedRegions.keys.toSet()
            overviewProblem = null
            publish()
            persistOverview()
            OverviewResult.Loaded(fresh.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val pause = (e as? SourceFailure)?.pauseMs ?: OVERVIEW_PAUSE_MS
            overviewPausedUntil = clock() + pause
            overviewProblem = "${src.name}: ${e.message ?: e.javaClass.simpleName}"
            OverviewResult.Unavailable(overviewProblem)
        }
    }

    /** True if the zoomed-out view of [bbox] needs no request: counts known, and every region loaded or too dense to load. */
    fun isOverviewCovered(bbox: BBox): Boolean {
        val grid = _counts.value ?: return false
        if (grid.estimate(bbox) > LIGHT_MAX) return true
        val r = regionRange(bbox)
        return r.count <= MAX_REGIONS && r.keys().all { it in fetchedRegions }
    }

    /**
     * Runs a request on a background thread, with a time limit. The map calls in from Android's main
     * thread, where reading the answer from the network throws (and a whole country's answer takes a
     * moment to read and parse).
     */
    private suspend fun <T> offMain(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            withTimeout(OVERVIEW_TIME_LIMIT_MS) { block() }
        } catch (e: TimeoutCancellationException) {
            throw SourceFailure("no answer within ${OVERVIEW_TIME_LIMIT_MS / 1000} s", OVERVIEW_PAUSE_MS)
        }
    }

    private fun regionEstimate(grid: CountGrid, key: Long): Long {
        val per = (REGION_DEG / CountGrid.CELL_DEG).toInt()
        var n = 0L
        for (a in 0 until per) {
            for (b in 0 until per) {
                n += grid.counts[CountGrid.key(latIndex(key) * per + a, lonIndex(key) * per + b)] ?: 0
            }
        }
        return n
    }

    private suspend fun restoreOverviewLocked() {
        if (overviewRestored) return
        overviewRestored = true
        val file = overviewFile ?: return
        val text = withContext(Dispatchers.IO) { if (file.exists()) file.readText() else null } ?: return
        // A whole country's cache is a few MB of JSON: read it off the main thread.
        runCatching {
            withContext(Dispatchers.Default) { restoreOverview(text) }
        }.onFailure { withContext(Dispatchers.IO) { file.delete() } }
    }

    private fun restoreOverview(text: String) {
        run {
            val root = Json.parseToJsonElement(text).jsonObject
            if (root["v"]?.jsonPrimitive?.contentOrNull != CACHE_VERSION) return
            val now = clock()
            val countsAt = root["countsAt"]!!.jsonPrimitive.long
            if (now - countsAt <= EXPIRE_AFTER_MS) {
                val counts = root["counts"]!!.jsonArray.associate { el ->
                    val a = el.jsonArray
                    CountGrid.key(a[0].jsonPrimitive.int, a[1].jsonPrimitive.int) to a[2].jsonPrimitive.int
                }
                _counts.value = CountGrid(counts, countsAt)
            }
            val regions = root["regions"]!!.jsonObject.mapNotNull { (k, v) ->
                val t = v.jsonPrimitive.long
                if (now - t > EXPIRE_AFTER_MS) null else k.toLong() to t
            }.toMap()
            val cams = root["cameras"]!!.jsonArray.mapNotNull { el ->
                val a = el.jsonArray
                val lat = a[1].jsonPrimitive.double
                val lon = a[2].jsonPrimitive.double
                if (regionKey(lat, lon) !in regions) return@mapNotNull null
                Camera(a[0].jsonPrimitive.content, lat, lon, a[3].jsonObject.mapValues { it.value.jsonPrimitive.content }, light = true)
            }
            fetchedRegions.putAll(regions)
            lightCameras = cams.associateBy { it.id }
            _loadedRegions.value = fetchedRegions.keys.toSet()
            publish()
        }
    }

    private var overviewRestored = false

    private suspend fun persistOverview() {
        val file = overviewFile ?: return
        val grid = _counts.value
        val cams = lightCameras
        val regions = HashMap(fetchedRegions)
        val text = withContext(Dispatchers.Default) { overviewJson(grid, regions, cams) }
        writeAtomically(file, text)
    }

    private fun overviewJson(grid: CountGrid?, regions: Map<Long, Long>, cams: Map<String, Camera>): String {
        val root = JsonObject(
            mapOf(
                "v" to JsonPrimitive(CACHE_VERSION),
                "countsAt" to JsonPrimitive(grid?.fetchedAt ?: 0L),
                "counts" to JsonArray(
                    grid?.counts?.map { (k, n) ->
                        JsonArray(listOf(JsonPrimitive(latIndex(k)), JsonPrimitive(lonIndex(k)), JsonPrimitive(n)))
                    }
                        .orEmpty()
                ),
                "regions" to JsonObject(regions.entries.associate { it.key.toString() to JsonPrimitive(it.value) }),
                "cameras" to JsonArray(
                    cams.values.map { c ->
                        JsonArray(
                            listOf(
                                JsonPrimitive(c.id),
                                JsonPrimitive(c.lat),
                                JsonPrimitive(c.lon),
                                JsonObject(c.tags.mapValues { JsonPrimitive(it.value) })
                            )
                        )
                    }
                )
            )
        )
        return root.toString()
    }

    // ---- persistence ----

    private suspend fun restoreLocked() {
        if (restored) return
        restored = true
        val file = cacheFile ?: return
        val text = withContext(Dispatchers.IO) { if (file.exists()) file.readText() else null } ?: return
        runCatching {
            val root = Json.parseToJsonElement(text).jsonObject
            if (root["v"]?.jsonPrimitive?.contentOrNull != CACHE_VERSION) return
            val now = clock()
            val cells = root["cells"]!!.jsonObject.mapNotNull { (k, v) ->
                val t = v.jsonPrimitive.long
                if (now - t > EXPIRE_AFTER_MS) null else k.toLong() to t
            }.toMap()
            val cams = root["cameras"]!!.jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val lat = o["lat"]!!.jsonPrimitive.double
                val lon = o["lon"]!!.jsonPrimitive.double
                if (cellKey(lat, lon) !in cells) return@mapNotNull null
                val tags = o["tags"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
                Camera(o["id"]!!.jsonPrimitive.content, lat, lon, tags)
            }
            fetchedCells.putAll(cells)
            detailed = cams.associateBy { it.id }
            publish()
        }.onFailure { withContext(Dispatchers.IO) { file.delete() } }
    }

    private suspend fun persist() {
        val file = cacheFile ?: return
        val root = JsonObject(
            mapOf(
                "v" to JsonPrimitive(CACHE_VERSION),
                "cells" to JsonObject(fetchedCells.entries.associate { it.key.toString() to JsonPrimitive(it.value) }),
                "cameras" to JsonArray(
                    detailed.values.map { c ->
                        JsonObject(
                            mapOf(
                                "id" to JsonPrimitive(c.id),
                                "lat" to JsonPrimitive(c.lat),
                                "lon" to JsonPrimitive(c.lon),
                                "tags" to JsonObject(c.tags.mapValues { JsonPrimitive(it.value) })
                            )
                        )
                    }
                )
            )
        )
        writeAtomically(file, root.toString())
    }

    private suspend fun writeAtomically(file: File, text: String) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    // ---- grid ----

    internal data class CellRange(val latMin: Int, val latMax: Int, val lonMin: Int, val lonMax: Int) {
        val count: Long get() = (latMax - latMin + 1).toLong() * (lonMax - lonMin + 1)
        fun keys(): List<Long> = (latMin..latMax).flatMap { la -> (lonMin..lonMax).map { lo -> key(la, lo) } }
        fun bbox() = BBox(latMin * CELL_DEG, lonMin * CELL_DEG, (latMax + 1) * CELL_DEG, (lonMax + 1) * CELL_DEG)
        fun regionBox() = BBox(latMin * REGION_DEG, lonMin * REGION_DEG, (latMax + 1) * REGION_DEG, (lonMax + 1) * REGION_DEG)
    }

    /** The box pulled in a hair, so squares that only touch its edge don't count. */
    private fun BBox.shrunk() = BBox(south + 1e-6, west + 1e-6, north - 1e-6, east - 1e-6)

    companion object {
        const val CELL_DEG = 0.02
        const val MAX_CELLS_PER_REQUEST = 48

        /** Side of the overview's squares, degrees (a whole number of [CountGrid.CELL_DEG]). */
        const val REGION_DEG = 1.0

        /** Most cameras the zoomed-out map loads for one view (Brazil has ~16 000, Germany ~76 000). */
        const val LIGHT_MAX = 40_000L
        private const val MAX_REGIONS = 65_000L
        const val OVERVIEW_PAUSE_MS = 60_000L
        const val OVERVIEW_TIME_LIMIT_MS = 45_000L
        const val STALE_AFTER_MS = 7L * 24 * 3600 * 1000
        const val EXPIRE_AFTER_MS = 60L * 24 * 3600 * 1000
        private const val CACHE_VERSION = "1"

        private fun index(deg: Double) = floor(deg / CELL_DEG).toInt()
        internal fun key(latIdx: Int, lonIdx: Int): Long = (latIdx.toLong() shl 32) or (lonIdx.toLong() and 0xFFFFFFFFL)
        internal fun latIndex(key: Long): Int = (key shr 32).toInt()
        internal fun lonIndex(key: Long): Int = key.toInt()
        internal fun cellKey(lat: Double, lon: Double) = key(index(lat), index(lon))
        private fun regionIndex(deg: Double) = floor(deg / REGION_DEG).toInt()
        internal fun regionKey(lat: Double, lon: Double) = key(regionIndex(lat), regionIndex(lon))
        internal fun regionRange(b: BBox) = CellRange(
            regionIndex(b.south.coerceIn(-90.0, 89.999999)),
            regionIndex(b.north.coerceIn(-90.0, 89.999999)),
            regionIndex(b.west.coerceIn(-180.0, 179.999999)),
            regionIndex(b.east.coerceIn(-180.0, 179.999999))
        )
        internal fun cellRange(b: BBox) = CellRange(
            index(b.south.coerceIn(-90.0, 90.0)),
            index(b.north.coerceIn(-90.0, 89.999999)),
            index(b.west.coerceIn(-180.0, 180.0)),
            index(b.east.coerceIn(-180.0, 179.999999))
        )
    }
}
