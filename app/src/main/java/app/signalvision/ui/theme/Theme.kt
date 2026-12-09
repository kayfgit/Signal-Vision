package app.signalvision.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Neon {
    val Cyan = Color(0xFF00F0FF)
    val Magenta = Color(0xFFFF2A6D)
    val Yellow = Color(0xFFFCEE0A)
    val Green = Color(0xFF05FFA1)
    val Ink = Color(0xFF0A0E14)
    val Panel = Color(0xE60F1620)
    val PanelSolid = Color(0xFF0F1620)
    val Line = Color(0x3300F0FF)
    val TextDim = Color(0xFF8FA3B3)
}

private val colors = darkColorScheme(
    primary = Neon.Cyan,
    onPrimary = Neon.Ink,
    secondary = Neon.Magenta,
    onSecondary = Color.White,
    tertiary = Neon.Yellow,
    background = Neon.Ink,
    onBackground = Color(0xFFE6F1F7),
    surface = Neon.PanelSolid,
    onSurface = Color(0xFFE6F1F7),
    surfaceVariant = Color(0xFF16212E),
    onSurfaceVariant = Neon.TextDim,
    surfaceContainer = Neon.PanelSolid,
    surfaceContainerHigh = Color(0xFF14202C),
    surfaceContainerLow = Neon.PanelSolid,
    outline = Neon.Line,
    error = Neon.Magenta
)

private val mono = FontFamily.Monospace

private val typography = Typography().run {
    copy(
        labelSmall = labelSmall.copy(fontFamily = mono, letterSpacing = 1.2.sp),
        labelMedium = labelMedium.copy(fontFamily = mono, letterSpacing = 1.sp)
    )
}

val HudTitle = TextStyle(fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 3.sp)

/** Default colour for text and icons that don't set one: light, for the dark theme. */
val ContentColor = Color(0xFFE6F1F7)

@Composable
fun SignalVisionTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography) {
        // Text() without a colour falls back to LocalContentColor, which is black outside a Surface.
        // Screens draw straight onto the dark background, so set a light default for everything.
        CompositionLocalProvider(LocalContentColor provides ContentColor, content = content)
    }
}
