package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.sharptalons.obsdirector.core.Director

/**
 * The booth's 4-digit PIN (0.28): the PC asks a phone it hasn't allowed yet for it before OBS
 * asks anyone to press Allow. [message] is the PC's own words: asked for, or wrong.
 */
@Composable
fun PinDialog(message: String) {
    Dialog(onDismissRequest = { Director.cancelPin() }) {
        Surface(color = T.surface, shape = RoundedCornerShape(28.dp)) { PinDialogBody(message) }
    }
}

/** What the PIN dialog shows, on its own so it can be drawn in place too. */
@Composable
fun PinDialogBody(message: String, autoFocus: Boolean = true) {
    var pin by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val ready = pin.length == 4
    val send = { if (ready) Director.sendPin(pin) }
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Booth PIN", style = Type.cardTitle.copy(color = T.text))
        Text(message, style = Type.body.copy(color = T.text))
        OutlinedTextField(
            value = pin,
            onValueChange = { v -> pin = v.filter { it.isDigit() }.take(4) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { send() }),
            textStyle = Type.body.copy(fontSize = 28.sp, letterSpacing = 12.sp, color = T.text),
            placeholder = { Text("4 digits", style = Type.body.copy(color = T.muted)) },
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Booth PIN, 4 digits" },
        )
        Text("Ask the person at the PC. Once this phone is allowed, it isn't asked again.", style = Type.small.copy(color = T.muted))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { Director.cancelPin() }) { Text("Cancel", style = Type.body.copy(color = T.muted)) }
            TextButton(onClick = send, enabled = ready) {
                Text("Connect", style = Type.body.copy(color = if (ready) T.text else T.muted, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}
