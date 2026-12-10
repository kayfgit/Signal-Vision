package app.signalvision.ui.log

import app.signalvision.log.GeoSample
import app.signalvision.log.SourceLocator
import app.signalvision.log.SourceSummary
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LayerEstimatesTest {
    private fun summary(id: String, samples: Int) = SourceSummary(id, "BLE", id, null, null, 0, 0L, samples, -50)

    /** Ten readings taken standing in one spot (at home, say), a few seconds apart. */
    private val stoodStill = (0 until 10).map { GeoSample(-23.5505, -46.6333, -60 - it % 3, 8f, it * 15_000L) }

    @Test
    fun aSignalRecordedWithoutWalkingStillShowsAsARoughArea() = runBlocking {
        val rough = SourceLocator.locate(stoodStill)!!
        assertNull("standing still can't give an exact spot", rough.lat)

        val shown = layerEstimates(listOf(summary("BLE:1", stoodStill.size))) { rough }

        assertEquals(listOf("BLE:1"), shown.map { it.summary.id })
    }

    @Test
    fun signalsWithTooFewReadingsStayOff() = runBlocking {
        val rough = SourceLocator.locate(stoodStill)!!
        val shown = layerEstimates(listOf(summary("BLE:1", SignalLogViewModel.MIN_SAMPLES_FOR_LAYER - 1))) { rough }
        assertEquals(emptyList<EstimatedSource>(), shown)
    }
}
