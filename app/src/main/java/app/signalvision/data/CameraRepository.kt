package app.signalvision.data

import java.io.File
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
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
 * Nothing is uploaded anywhere: the only network traffic is the Overpass bounding-box query.
 */
class CameraRepository(
    private val client: CameraFetcher,
    private val cacheFile: File?,
    private val clock: () -> Long = System::currentTimeMillis
) {
    sealed interface LoadResult {
        data object UpToDate : LoadResult
        data class Loaded(val count: Int) : LoadResult
        data object AreaTooLarge : LoadResult
    }

    private val mutex = Mutex()
    private val fetchedCells = HashMap<Long, Long>() // cell key -> fetch time (ms)
    private val _cameras = MutableStateFlow<Map<String, Camera>>(emptyMap())
    val cameras: StateFlow<Map<String, Camera>> = _cameras.asStateFlow()

    private var restored = false

    /** Loads the on-device cache once. Safe to call repeatedly. */
    suspend fun restore() = mutex.withLock { restoreLocked() }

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

        val updated = HashMap(_cameras.value)
        updated.values.removeAll { box.contains(it.lat, it.lon) }
        fresh.forEach { updated[it.id] = it }
        range.keys().forEach { fetchedCells[it] = now }
        _cameras.value = updated
        persist()
        LoadResult.Loaded(fresh.size)
    }

    /** True if every cell of [bbox] has been fetched at some point (fresh or not). */
    fun isCovered(bbox: BBox): Boolean {
        val range = cellRange(bbox)
        return range.count <= MAX_CELLS_PER_REQUEST && range.keys().all { it in fetchedCells }
    }

    suspend fun clear() = mutex.withLock {
        fetchedCells.clear()
        _cameras.value = emptyMap()
        withContext(Dispatchers.IO) { cacheFile?.delete() }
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
            _cameras.value = cams.associateBy { it.id }
        }.onFailure { withContext(Dispatchers.IO) { file.delete() } }
    }

    private suspend fun persist() {
        val file = cacheFile ?: return
        val root = JsonObject(
            mapOf(
                "v" to JsonPrimitive(CACHE_VERSION),
                "cells" to JsonObject(fetchedCells.entries.associate { it.key.toString() to JsonPrimitive(it.value) }),
                "cameras" to JsonArray(
                    _cameras.value.values.map { c ->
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
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    // ---- grid ----

    internal data class CellRange(val latMin: Int, val latMax: Int, val lonMin: Int, val lonMax: Int) {
        val count: Long get() = (latMax - latMin + 1).toLong() * (lonMax - lonMin + 1)
        fun keys(): List<Long> = (latMin..latMax).flatMap { la -> (lonMin..lonMax).map { lo -> key(la, lo) } }
        fun bbox() = BBox(latMin * CELL_DEG, lonMin * CELL_DEG, (latMax + 1) * CELL_DEG, (lonMax + 1) * CELL_DEG)
    }

    companion object {
        const val CELL_DEG = 0.02
        const val MAX_CELLS_PER_REQUEST = 48
        const val STALE_AFTER_MS = 7L * 24 * 3600 * 1000
        const val EXPIRE_AFTER_MS = 60L * 24 * 3600 * 1000
        private const val CACHE_VERSION = "1"

        private fun index(deg: Double) = floor(deg / CELL_DEG).toInt()
        internal fun key(latIdx: Int, lonIdx: Int): Long = (latIdx.toLong() shl 32) or (lonIdx.toLong() and 0xFFFFFFFFL)
        internal fun latIndex(key: Long): Int = (key shr 32).toInt()
        internal fun lonIndex(key: Long): Int = key.toInt()
        internal fun cellKey(lat: Double, lon: Double) = key(index(lat), index(lon))
        internal fun cellRange(b: BBox) = CellRange(
            index(b.south.coerceIn(-90.0, 90.0)),
            index(b.north.coerceIn(-90.0, 89.999999)),
            index(b.west.coerceIn(-180.0, 180.0)),
            index(b.east.coerceIn(-180.0, 179.999999))
        )
    }
}
