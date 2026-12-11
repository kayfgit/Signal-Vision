package app.signalvision.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test
import org.maplibre.android.style.expressions.Expression

/** The map's cluster numbers add up cameras and count squares alike ("n"). */
class ClusterExpressionTest {
    @Test
    fun clusterNumbersAreAbbreviatedLikeMapLibres() {
        val e = CameraMapController.abbreviated(Expression.get("n")).toString()
        val n = """["get", "n"]"""
        assertEquals(
            """["case", [">=", $n, 10000.0], ["concat", ["to-string", ["round", ["/", $n, 1000.0]]], "k"], """ +
                """[">=", $n, 1000.0], ["concat", ["to-string", ["/", ["round", ["/", $n, 100.0]], 10.0]], "k"], """ +
                """["to-string", $n]]""",
            e
        )
    }

    @Test
    fun clustersSumTheirNumbers() {
        assertEquals(
            "[\"+\", [\"accumulated\"], [\"get\", \"n\"]]",
            Expression.sum(Expression.accumulated(), Expression.get("n")).toString()
        )
    }
}
