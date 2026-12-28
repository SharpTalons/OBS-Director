package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.ClipCopy

/** "Name the copy": the field comes filled with [suggested], all of it chosen and the keyboard up, so typing replaces it. */
@Composable
internal fun NameCopySheet(suggested: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(suggested, TextRange(0, suggested.length))) }
    val clean = name.text.trim()
    BoxSheet("Name the copy", null, onClose = onCancel,
        main = BoxKey(if (clean.isEmpty()) "Type a name" else "Save", enabled = clean.isNotEmpty()) { onSave(clean) },
        second = BoxKey("Cancel") { onCancel() }) {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) { runCatching { focus.requestFocus(); keyboard?.show() } }
        Box(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).background(T.raised).border(2.dp, T.primary, RoundedCornerShape(18.dp))
            .padding(horizontal = 20.dp, vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(name, { if (it.text.length <= ClipCopy.NAME_MAX) name = it }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Name of the copy" },
                singleLine = true, textStyle = Type.bodyLarge.copy(fontSize = 18.sp, color = T.text), cursorBrush = SolidColor(T.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (clean.isNotEmpty()) onSave(clean) }))
        }
    }
}
