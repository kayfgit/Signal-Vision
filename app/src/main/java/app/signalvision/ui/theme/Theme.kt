package app.signalvision.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Blackout: true black, greys for structure, white as the only accent. Colour is kept for meaning
 * (red: camera-like or destructive, amber: needs attention, green: good) and for signal strength.
 */
object Blackout {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF0E0E0E)
    val SurfaceHigh = Color(0xFF1A1A1A)
    val Line = Color(0xFF262626)
    val Text = Color(0xFFF5F5F5)
    val TextDim = Color(0xFF8A8A8A)
    val TextFaint = Color(0xFF4A4A4A)
    val Accent = Color(0xFFFFFFFF)

    /** Translucent black for controls floating over the camera or the map. */
    val Glass = Color(0xC7000000)
    val GlassLine = Color(0x1FFFFFFF)

    val Red = Color(0xFFFF453A)
    val Amber = Color(0xFFFFB340)
    val Green = Color(0xFF30D158)
    val Blue = Color(0xFF64D2FF)
    val Purple = Color(0xFFBF5AF2)
}

private val colors = darkColorScheme(
    primary = Blackout.Accent,
    onPrimary = Blackout.Black,
    primaryContainer = Blackout.SurfaceHigh,
    onPrimaryContainer = Blackout.Text,
    secondary = Blackout.Accent,
    onSecondary = Blackout.Black,
    secondaryContainer = Blackout.SurfaceHigh,
    onSecondaryContainer = Blackout.Text,
    tertiary = Blackout.Accent,
    background = Blackout.Black,
    onBackground = Blackout.Text,
    surface = Blackout.Surface,
    onSurface = Blackout.Text,
    surfaceVariant = Blackout.SurfaceHigh,
    onSurfaceVariant = Blackout.TextDim,
    surfaceContainerLowest = Blackout.Black,
    surfaceContainerLow = Blackout.Surface,
    surfaceContainer = Blackout.Surface,
    surfaceContainerHigh = Blackout.SurfaceHigh,
    surfaceContainerHighest = Blackout.SurfaceHigh,
    surfaceTint = Color.Transparent,
    outline = Blackout.Line,
    outlineVariant = Blackout.Line,
    error = Blackout.Red,
    scrim = Color(0xB3000000)
)

private val base = Typography()

private val typography = base.copy(
    headlineMedium = base.headlineMedium.copy(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
    bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, letterSpacing = 0.sp),
    bodySmall = base.bodySmall.copy(fontSize = 13.sp, letterSpacing = 0.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelMedium = base.labelMedium.copy(fontSize = 13.sp, letterSpacing = 0.sp),
    labelSmall = base.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp)
)

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Numbers that line up and don't jitter as they change. */
val Numeric = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun SignalVisionTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes) {
        // Text() without a colour falls back to LocalContentColor, which is black outside a Surface.
        // Screens draw straight onto the black background, so set a light default for everything.
        CompositionLocalProvider(LocalContentColor provides Blackout.Text, content = content)
    }
}
