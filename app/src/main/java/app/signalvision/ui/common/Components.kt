package app.signalvision.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.signalvision.ui.theme.Blackout

/** Translucent black with a hairline edge, for controls floating over the camera picture or the map. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(50)): Modifier = this
    .clip(shape)
    .background(Blackout.Glass, shape)
    .border(0.5.dp, Blackout.GlassLine, shape)

/** A big left-aligned screen title with an optional quiet line under it, and actions on the right. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Blackout.TextDim,
    subtitleAlert: String? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    buildAnnotatedString {
                        append(subtitle)
                        if (subtitleAlert != null) withStyle(SpanStyle(color = Blackout.Red)) { append(" · $subtitleAlert") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1
                )
            }
        }
        actions()
    }
}

/** Text tabs: the selected one sits on a soft pill, the rest are quiet. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Blackout.Surface, RoundedCornerShape(50))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Blackout.SurfaceHigh else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(o) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label(o),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (on) Blackout.Text else Blackout.TextDim,
                    maxLines = 1
                )
            }
        }
    }
}

/** A round button floating over the map or camera. [active] fills it white. */
@Composable
fun RoundButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color = Blackout.Text,
    size: Dp = 46.dp
) {
    Box(
        modifier
            .size(size)
            .then(if (active) Modifier.clip(CircleShape).background(Blackout.Accent) else Modifier.glass(CircleShape))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = if (active) Blackout.Black else tint, modifier = Modifier.size(22.dp))
    }
}

/** The one filled button on a screen: white pill, black text. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Blackout.Accent,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Blackout.Black),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** A quiet text button. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Blackout.Text, enabled: Boolean = true) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled, shape = RoundedCornerShape(50)) {
        Text(text, color = if (enabled) color else Blackout.TextFaint, style = MaterialTheme.typography.labelLarge)
    }
}

/** A one-line note with a coloured dot and an optional action, e.g. "Bluetooth is off · Turn on". */
@Composable
fun Notice(text: String, modifier: Modifier = Modifier, color: Color = Blackout.Amber, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Blackout.Surface, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(color, 6.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (action != null) QuietButton(action, onAction)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

/** Small quiet heading over a group of settings. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Blackout.TextDim,
        modifier = modifier.padding(top = 16.dp, bottom = 6.dp)
    )
}

/** A row with a label, an optional quiet value under it and a switch. */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    dot: Color? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot != null) {
            Dot(dot, 8.dp)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Blackout.TextDim)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = blackoutSwitch())
    }
}

@Composable
fun blackoutSwitch() = SwitchDefaults.colors(
    checkedThumbColor = Blackout.Black,
    checkedTrackColor = Blackout.Accent,
    checkedBorderColor = Blackout.Accent,
    uncheckedThumbColor = Blackout.TextDim,
    uncheckedTrackColor = Blackout.Black,
    uncheckedBorderColor = Blackout.Line
)

/** A bottom sheet on near-black with an optional title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    onDismiss: () -> Unit,
    title: String? = null,
    skipPartiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded),
        containerColor = Blackout.Surface,
        scrimColor = Color(0x99000000),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
            }
            content()
        }
    }
}

/**
 * A big tap target for a main feature: icon, name and a short state line under it ([status] with a [statusColor]
 * dot, e.g. "On" in green).
 */
@Composable
fun FeatureTile(
    icon: ImageVector,
    title: String,
    status: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusColor: Color? = null
) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Blackout.Surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).background(Blackout.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Blackout.Text, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (statusColor != null) {
                    Dot(statusColor, 6.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    color = Blackout.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
