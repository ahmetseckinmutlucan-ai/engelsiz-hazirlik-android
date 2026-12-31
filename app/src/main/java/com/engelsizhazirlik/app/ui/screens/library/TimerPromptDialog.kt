package com.engelsizhazirlik.app.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextField

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerPromptDialog(
    onDismiss: () -> Unit,
    onStartWithMinutes: (Int) -> Unit
) {
    val presets = listOf(15, 20, 30, 45, 60, 120)
    var customInput by rememberSaveable { mutableStateOf("") }
    var customError by rememberSaveable { mutableStateOf<String?>(null) }
    val dialogTitle = stringResource(R.string.timer_prompt_title)
    val invalidMsg = stringResource(R.string.timer_custom_error)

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
                Text(stringResource(R.string.timer_prompt_question))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { minutes ->
                        AccessibleOutlinedButton(
                            onClick = { onStartWithMinutes(minutes) },
                            onClickLabel = stringResource(R.string.timer_preset_click, minutes)
                        ) {
                            Text(stringResource(R.string.timer_preset_minutes, minutes))
                        }
                    }
                }
                AccessibleTextField(
                    value = customInput,
                    onValueChange = {
                        customInput = it.filter { ch -> ch.isDigit() }
                        customError = null
                    },
                    label = stringResource(R.string.timer_custom_label),
                    errorText = customError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                AccessibleButton(
                    onClick = {
                        val minutes = customInput.toIntOrNull()
                        if (minutes != null && minutes in 1..360) {
                            onStartWithMinutes(minutes)
                        } else {
                            customError = invalidMsg
                        }
                    },
                    onClickLabel = stringResource(R.string.timer_start_with_custom),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.timer_start_with_custom))
                }
            }
        },
        confirmButton = {
            AccessibleTextButton(
                onClick = { onStartWithMinutes(0) },
                onClickLabel = stringResource(R.string.timer_start_without)
            ) {
                Text(stringResource(R.string.timer_start_without))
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
