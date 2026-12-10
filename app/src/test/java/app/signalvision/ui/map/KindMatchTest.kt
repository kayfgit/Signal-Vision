package app.signalvision.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test
import org.maplibre.android.style.expressions.Expression.literal

class KindMatchTest {
    @Test
    fun fallbackComesLastAfterEveryLabelOutputPair() {
        val e = kindMatch(listOf("fixed" to literal("blue"), "dome" to literal("purple")), literal("grey"))
        assertEquals(
            listOf("match", listOf("get", "kind"), "fixed", "blue", "dome", "purple", "grey"),
            e.toArray().map { if (it is Array<*>) it.toList() else it }
        )
    }

    @Test
    fun everyCameraKindGetsItsOwnColour() {
        val kinds = app.signalvision.data.CameraKind.entries
        val e = kindMatch(kinds.map { it.key to literal(it.name) }, literal("fallback"))
        val parts = e.toArray().toList()
        assertEquals(3 + kinds.size * 2, parts.size)
        assertEquals("fallback", parts.last())
        kinds.forEachIndexed { i, k ->
            assertEquals(k.key, parts[2 + i * 2])
            assertEquals(k.name, parts[3 + i * 2])
        }
    }
}
