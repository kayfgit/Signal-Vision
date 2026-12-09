package app.signalvision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.signalvision.ui.theme.Neon

/** The app's sections. Signals is home: the app is about signals, cameras are one kind of signal source. */
enum class Tab(val label: String, val icon: ImageVector) {
    SIGNALS("SIGNALS", Icons.Filled.Sensors),
    AR("AR VIEW", Icons.Filled.ViewInAr),
    MAP("MAP", Icons.Filled.Map),
    OPTICAL("IR / LENS", Icons.Filled.CenterFocusWeak),
    EXTRAS("EXTRAS", Icons.Filled.GraphicEq)
}

@Composable
fun NavBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Neon.PanelSolid)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Neon.Line))
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Tab.entries.forEach { tab ->
                val selected = tab == current
                Column(
                    Modifier
                        .clickable(role = Role.Tab) { onSelect(tab) }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .width(48.dp)
                            .height(28.dp)
                            .background(if (selected) Neon.Cyan.copy(alpha = 0.16f) else Neon.PanelSolid, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(tab.icon, null, tint = if (selected) Neon.Cyan else Neon.TextDim, modifier = Modifier.size(22.dp))
                    }
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) Neon.Cyan else Neon.TextDim
                    )
                }
            }
        }
    }
}
