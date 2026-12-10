package app.signalvision.ui.log

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.signalvision.log.GeoSample
import app.signalvision.log.Recording
import app.signalvision.log.SignalLogDb
import app.signalvision.log.SourceEstimate
import app.signalvision.log.SourceLocator
import app.signalvision.log.SourceSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A logged signal with its estimated location, for the map's "estimated sources" layer. */
data class EstimatedSource(val summary: SourceSummary, val estimate: SourceEstimate)

/**
 * The signals the map's "show all" layer draws, from the log's list, strongest evidence first. Signals that
 * couldn't be pinned down (recorded without walking around them) still show, as a rough dashed area.
 */
internal suspend fun layerEstimates(list: List<SourceSummary>, locate: suspend (String) -> SourceEstimate?): List<EstimatedSource> =
    list.filter { it.samples >= SignalLogViewModel.MIN_SAMPLES_FOR_LAYER }
        .take(SignalLogViewModel.MAX_ESTIMATES)
        .mapNotNull { s -> locate(s.id)?.let { EstimatedSource(s, it) } }

/** The signal log on the map: what's been recorded, and where each signal probably comes from. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SignalLogViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = SignalLogDb.get(app).dao()

    val recording: StateFlow<Recording.State> = Recording.state

    val summaries: StateFlow<List<SourceSummary>> = dao.summaries().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )
    val sampleCount: StateFlow<Int> = dao.sampleCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    /** On by default: recording and then finding an empty map reads as "it didn't work". */
    private val _showAll = MutableStateFlow(true)
    val showAll: StateFlow<Boolean> = _showAll.asStateFlow()

    /** The selected signal's heat cells and location estimate; refreshed as new readings come in. */
    val selected: StateFlow<EstimatedSource?> = combine(_selectedId, summaries) { id, list -> list.find { it.id == id } }
        .distinctUntilChanged { a, b -> a?.id == b?.id && a?.samples == b?.samples }
        .mapLatest { s -> s?.let { EstimatedSource(it, locate(it.id) ?: return@mapLatest null) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val arPinsWanted = MutableStateFlow(false)

    /** Estimates for every logged signal with enough readings, while the map layer or the AR layer wants them. */
    private val located: StateFlow<List<EstimatedSource>> = combine(_showAll, arPinsWanted, summaries) { on, ar, list ->
        if (on || ar) list else emptyList()
    }
        .debounce(3_000) // the log updates every 5 s while recording; no need to redo 80 fits more often
        .mapLatest { list -> layerEstimates(list) { locate(it) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Locations of every logged signal with enough readings, exact or rough (when the map layer is on). */
    val estimates: StateFlow<List<EstimatedSource>> = combine(located, _showAll) { list, on -> if (on) list else emptyList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The same for the AR view's "logged signals" layer (while [setArPinsWanted] is on; it skips rough ones). */
    val arPins: StateFlow<List<EstimatedSource>> = combine(located, arPinsWanted) { list, on -> if (on) list else emptyList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setArPinsWanted(on: Boolean) {
        arPinsWanted.value = on
    }

    fun select(id: String?) {
        _selectedId.value = id
    }

    fun setShowAll(on: Boolean) {
        _showAll.value = on
    }

    fun startRecording() = Recording.start(getApplication())

    fun stopRecording() = Recording.stop(getApplication())

    fun delete(id: String) {
        if (_selectedId.value == id) _selectedId.value = null
        viewModelScope.launch(Dispatchers.IO) { dao.delete(id) }
    }

    fun deleteAll() {
        _selectedId.value = null
        viewModelScope.launch(Dispatchers.IO) { dao.deleteAll() }
    }

    private suspend fun locate(id: String): SourceEstimate? {
        val samples = withContext(Dispatchers.IO) { dao.samples(id) }
        return SourceLocator.locate(samples.map { GeoSample(it.lat, it.lon, it.rssi, it.accuracyM, it.time) })
    }

    companion object {
        const val MIN_SAMPLES_FOR_LAYER = 8
        const val MAX_ESTIMATES = 80
    }
}
