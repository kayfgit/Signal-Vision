package app.signalvision.signals

import org.junit.Assert.assertEquals
import org.junit.Test

class CellsTest {

    @Test
    fun `serving cells come first, then the strongest, without unknown values`() {
        val list = listOf(
            CellReading("LTE", -80, 4, registered = false),
            CellReading("LTE", Int.MAX_VALUE, 0, registered = false),
            CellReading("5G", -100, 2, registered = true),
            CellReading("3G", -70, 4, registered = false)
        )
        val sorted = Cells.sorted(list)
        assertEquals(listOf(-100, -70, -80), sorted.map { it.dbm })
    }

    @Test
    fun `summary skips a missing operator`() {
        assertEquals("LTE · -95 dBm · good", Cells.summary(CellReading("LTE", -95, 3, true)))
        assertEquals("5G · Vivo · -88 dBm · great", Cells.summary(CellReading("5G", -88, 4, true, "Vivo")))
    }

    @Test
    fun `strength is clamped to 0 to 1`() {
        assertEquals(0f, Cells.strength(-140), 0f)
        assertEquals(0.5f, Cells.strength(-95), 0.001f)
        assertEquals(1f, Cells.strength(-50), 0f)
    }
}
