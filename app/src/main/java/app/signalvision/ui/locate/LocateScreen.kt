package app.signalvision.ui.locate

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.signalvision.data.RttRanger
import app.signalvision.locate.Move
import app.signalvision.ui.common.Dot
import app.signalvision.ui.common.glass
import app.signalvision.ui.theme.Blackout
import app.signalvision.ui.theme.Numeric
import kotlin.math.roundToInt

/** The AR tab's two faces: the guided finder (default) and the original AR overlay. */
enum class ArMode(val label: String) {
    LOCATE("Locate"),
    AR("AR view")
}

/** Dim layer, arrow, wedge, turn ring and the one instruction that matters right now. */
@Composable
fun LocateOverlay(ui: LocateUi, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(DIM), contentAlignment = Alignment.Center) {
        when {
            !ui.hasTarget -> Message("Pick a signal to find")
            !ui.tracking -> Message(ui.hint ?: "Move the phone slowly")
            else -> Finder(ui)
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = Blackout.TextDim,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(32.dp)
    )
}

@Composable
private fun Finder(ui: LocateUi) {
    val ins = ui.instruction
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Dial(ui, Modifier.size(260.dp))
        val (big, small) = words(ui)
        Text(
            big,
            style = if (ins.move == Move.WALK && ui.distanceM != null) {
                MaterialTheme.typography.displayMedium.merge(Numeric)
            } else {
                MaterialTheme.typography.headlineSmall
            },
            fontWeight = FontWeight.SemiBold,
            color = if (ins.move == Move.FOUND) Blackout.Green else Blackout.Text
        )
        if (small != null) {
            Text(
                small,
                style = MaterialTheme.typography.bodyMedium.merge(Numeric),
                color = Blackout.TextDim,
                modifier = Modifier.padding(top = 0.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ui.live?.let { Pill("${it.rssi} dBm", null) }
            if (ui.rtt == RttRanger.Status.RANGING && ui.ranges > 0) Pill("Distance ping", Blackout.Green)
            if (ui.slow && ui.ranges == 0) Pill("Updates slowly", Blackout.Amber)
        }
    }
}

/** Headline and a quieter second line. */
internal fun words(ui: LocateUi): Pair<String, String?> = when (ui.instruction.move) {
    Move.SPIN -> "Turn slowly" to "Phone in front of you"

    Move.STEP_ASIDE -> (if (ui.slow) "Walk this way" else "Step aside") to "${metres(ui.instruction.metresLeft)} more"

    Move.WALK -> {
        val d = ui.distanceM
        if (d == null) {
            "Walk this way" to null
        } else {
            val lo = ui.distanceLowM
            val hi = ui.distanceHighM
            metres(d) to if (lo != null && hi != null && hi - lo >= 1f) "${metres(lo, unit = false)}–${metres(hi)}" else null
        }
    }

    Move.FOUND -> "It's here" to "Within about a metre"
}

private fun metres(m: Float, unit: Boolean = true): String {
    val v = if (m <
        10f
    ) {
        ((m * 2).roundToInt() / 2f).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }
    } else {
        m.roundToInt().toString()
    }
    return if (unit) "$v m" else v
}

@Composable
private fun Pill(text: String, dot: Color?) {
    Row(Modifier.glass().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) {
            Dot(dot, 6.dp)
            Spacer(Modifier.size(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium.merge(Numeric), color = Blackout.TextDim)
    }
}

@Composable
private fun Dial(ui: LocateUi, modifier: Modifier) {
    val ins = ui.instruction
    // Smooth the arrow so sensor jitter doesn't make it twitch; take the short way round.
    val unwrapped = remember { mutableFloatStateOf(0f) }
    ui.arrowDeg?.let { target ->
        val cur = unwrapped.floatValue
        var d = (target - cur) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        unwrapped.floatValue = cur + d
    }
    val arrow by animateFloatAsState(unwrapped.floatValue, tween(220), label = "arrow")
    val spread by animateFloatAsState(ui.spreadDeg.coerceIn(6f, 180f), tween(400), label = "spread")
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(
        0.85f,
        1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse"
    )
    val description = when (ins.move) {
        Move.SPIN -> "Turn on the spot: ${ins.sectorsDone.count { it }} of ${ins.sectorsDone.size} directions done"
        Move.FOUND -> "Found"
        else -> ui.arrowDeg?.let { "Arrow ${it.roundToInt()} degrees from straight ahead" } ?: "No direction yet"
    }
    Box(modifier.semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            // The ring: in a turn it shows which directions have readings, with "ahead" at the top.
            if (ins.move == Move.SPIN && ins.sectorsDone.isNotEmpty()) {
                val n = ins.sectorsDone.size
                val step = 360f / n
                for (i in 0 until n) {
                    val worldCenter = -180f + (i + 0.5f) * step
                    val screen = worldCenter - ui.facingDeg - 90f
                    drawArc(
                        if (ins.sectorsDone[i]) Blackout.Text else Blackout.TextFaint,
                        screen - step / 2 + 3f,
                        step - 6f,
                        useCenter = false,
                        topLeft = Offset(c.x - r * 0.92f, c.y - r * 0.92f),
                        size = Size(r * 1.84f, r * 1.84f),
                        style = Stroke(width = r * 0.07f, cap = StrokeCap.Round)
                    )
                }
                // Where you face now.
                drawCircle(Blackout.Text, r * 0.045f, Offset(c.x, c.y - r * 0.74f))
            } else {
                drawCircle(Blackout.Line, r * 0.92f, c, style = Stroke(width = r * 0.012f))
            }

            if (ins.move == Move.FOUND) {
                drawCircle(Blackout.Green.copy(alpha = 0.18f), r * 0.6f * pulse.value, c)
                drawCircle(Blackout.Green, r * 0.6f * pulse.value, c, style = Stroke(width = r * 0.03f))
                drawCircle(Blackout.Green, r * 0.08f, c)
                return@Canvas
            }
            if (ui.arrowDeg == null) return@Canvas
            val faint = ins.move == Move.SPIN
            // Confidence wedge: the arc the source is in, about two times out of three.
            if (ins.move != Move.STEP_ASIDE) {
                drawArc(
                    Blackout.Text.copy(alpha = if (faint) 0.05f else 0.1f),
                    arrow - 90f - spread,
                    spread * 2,
                    useCenter = true,
                    topLeft = Offset(c.x - r * 0.84f, c.y - r * 0.84f),
                    size = Size(r * 1.68f, r * 1.68f)
                )
            }
            rotate(arrow, c) {
                arrow(
                    c,
                    r,
                    if (faint) {
                        Blackout.TextFaint
                    } else if (ins.move ==
                        Move.STEP_ASIDE
                    ) {
                        Blackout.Amber
                    } else {
                        Blackout.Text
                    }
                )
            }
        }
    }
}

/** A bold arrow pointing up from the centre. */
private fun DrawScope.arrow(c: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - r * 0.72f)
        lineTo(c.x + r * 0.30f, c.y - r * 0.30f)
        lineTo(c.x + r * 0.11f, c.y - r * 0.30f)
        lineTo(c.x + r * 0.11f, c.y + r * 0.42f)
        lineTo(c.x - r * 0.11f, c.y + r * 0.42f)
        lineTo(c.x - r * 0.11f, c.y - r * 0.30f)
        lineTo(c.x - r * 0.30f, c.y - r * 0.30f)
        close()
    }
    drawPath(p, color)
}

private val DIM = Color(0x99000000)
