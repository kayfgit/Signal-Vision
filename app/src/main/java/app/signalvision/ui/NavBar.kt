package app.signalvision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.signalvision.ui.common.Dot
import app.signalvision.ui.theme.Blackout

/** The app's sections. Signals is home: the app is about signals, cameras are one kind of signal source. */
enum class Tab(val label: String, val icon: ImageVector) {
    SIGNALS("Signals", Icons.Outlined.Sensors),
    AR("AR view", Icons.Outlined.ViewInAr),
    MAP("Map", Icons.Outlined.Map),
    OPTICAL("IR / Lens", Icons.Outlined.CenterFocusWeak),
    EXTRAS("Extras", Icons.Outlined.GraphicEq)
}

/** Icons only, on black; the selected one is white with a dot under it. */
@Composable
fun NavBar(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Blackout.Black)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        Tab.entries.forEach { tab ->
            val selected = tab == current
            Column(
                Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = false, radius = 28.dp),
                        role = Role.Tab
                    ) { onSelect(tab) }
                    .semantics {
                        contentDescription = tab.label
                        this.selected = selected
                    }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    tab.icon,
                    null,
                    tint = if (selected) Blackout.Text else Blackout.TextDim.copy(alpha = 0.75f),
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.height(6.dp))
                Box(Modifier.size(4.dp)) { if (selected) Dot(Blackout.Text, 4.dp) else Dot(Color.Transparent, 4.dp) }
            }
        }
    }
}
