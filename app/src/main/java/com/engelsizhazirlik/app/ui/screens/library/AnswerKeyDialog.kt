package com.engelsizhazirlik.app.ui.screens.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.parser.TxtExtractor
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextField

@Composable
fun AnswerKeyDialog(
    onDismiss: () -> Unit,
    onSaveRawKey: (String) -> Boolean
) {
    val context = LocalContext.current
    var rawText by rememberSaveable { mutableStateOf("") }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    val dialogTitle = stringResource(R.string.answer_key_dialog_title)
    val invalidMsg = stringResource(R.string.answer_key_field_error)
    val dictationMissing = stringResource(R.string.voice_dictate_unavailable)

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    TxtExtractor.decodeBytes(stream.readBytes())
                }
            }.getOrNull()?.let { loaded ->
                rawText = loaded
                errorText = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { paneTitle = dialogTitle },
        title = {
            Text(
                text = dialogTitle,
                modifier = Modifier.semantics { heading() }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.answer_key_dialog_desc))
                AccessibleTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        errorText = null
                    },
                    label = stringResource(R.string.answer_key_field_label),
                    errorText = errorText,
                    singleLine = false,
                    minLines = 3,
                    enableVoiceDictation = true,
                    onVoiceDictationUnavailable = { errorText = dictationMissing }
                )
                AccessibleOutlinedButton(
                    onClick = { filePicker.launch(arrayOf("text/plain", "*/*")) },
                    onClickLabel = stringResource(R.string.answer_key_pick_file_click),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.answer_key_pick_file))
                }
            }
        },
        confirmButton = {
            AccessibleButton(
                onClick = {
                    val saved = onSaveRawKey(rawText)
                    if (saved) onDismiss() else errorText = invalidMsg
                },
                onClickLabel = stringResource(R.string.save_click_label)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            AccessibleTextButton(
                onClick = onDismiss,
                onClickLabel = stringResource(R.string.cancel_click_label)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
