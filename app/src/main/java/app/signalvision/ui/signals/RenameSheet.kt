package app.signalvision.ui.signals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.signalvision.signals.Identity
import app.signalvision.signals.SignalKind
import app.signalvision.signals.SignalNames
import app.signalvision.signals.SignalSource
import app.signalvision.signals.label
import app.signalvision.signals.makerName
import app.signalvision.ui.common.PrimaryButton
import app.signalvision.ui.common.QuietButton
import app.signalvision.ui.common.Sheet
import app.signalvision.ui.theme.Blackout

/**
 * Give a signal your own name ("My watch"). [onSave] gets the typed text; blank means "remove the name".
 * Typing the name it already broadcasts also removes yours, so its own name shows again.
 */
@Composable
fun RenameSheet(source: SignalSource, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val start = source.customName ?: source.name.orEmpty()
    var text by rememberSaveable(source.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(start, TextRange(0, start.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun save() {
        val typed = SignalNames.normalize(text.text)
        onSave(if (typed == null || typed == source.name) "" else typed)
        onDismiss()
    }

    Sheet(onDismiss, title = "Name", skipPartiallyExpanded = true) {
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                renameDetail(source),
                style = MaterialTheme.typography.bodySmall,
                color = Blackout.TextDim
            )
            OutlinedTextField(
                text,
                { if (it.text.length <= SignalNames.MAX_LENGTH * 2) text = it },
                placeholder = { Text(source.copy(customName = null).label) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
            if (source.privateAddress) {
                Text(
                    "Changes its address now and then. The app follows it while it stays nearby, " +
                        "but may not recognise it after it's been away",
                    style = MaterialTheme.typography.bodySmall,
                    color = Blackout.Amber
                )
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (source.customName != null) {
                    QuietButton("Remove name", {
                        onSave("")
                        onDismiss()
                    }, color = Blackout.Red)
                }
                Spacer(Modifier.weight(1f))
                QuietButton("Cancel", onDismiss, color = Blackout.TextDim)
                PrimaryButton("Save", ::save)
            }
            Text("On this phone only", style = MaterialTheme.typography.bodySmall, color = Blackout.TextFaint)
        }
    }
}

/** What it is, so you can tell which one you're naming: kind, maker, its own name if you renamed it. */
internal fun renameDetail(s: SignalSource): String = listOfNotNull(
    if (s.kind == SignalKind.WIFI) "Wi-Fi" else "Bluetooth",
    s.makerName,
    s.identity?.takeIf { it.specificity > Identity.MAKER && (s.customName != null || s.name != null) }?.label,
    s.name?.takeIf { s.customName != null }?.let { "Broadcasts “$it”" },
    s.address.takeUnless { s.privateAddress }
).joinToString(" · ")
