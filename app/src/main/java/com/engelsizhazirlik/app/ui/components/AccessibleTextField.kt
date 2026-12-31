package com.engelsizhazirlik.app.ui.components

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.AutofillNode
import androidx.compose.ui.autofill.AutofillType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAutofill
import androidx.compose.ui.platform.LocalAutofillTree
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import com.engelsizhazirlik.app.R

enum class AccessibleAutofillHint {
    NONE,
    EMAIL,
    PASSWORD
}

/**
 * Accessible OutlinedTextField enforcing:
 * - Immediate screen-reader error announcement via SemanticsProperties.Error (error("..."))
 * - Optional WCAG 3.3.8 Autofill hint support (e.g. EmailAddress, Password)
 * - Optional Turkish voice dictation (RecognizerIntent) trailing button
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AccessibleTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    errorText: String? = null,
    supportingText: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    autofillHint: AccessibleAutofillHint = AccessibleAutofillHint.NONE,
    enableVoiceDictation: Boolean = false,
    onVoiceDictationUnavailable: (() -> Unit)? = null
) {
    val dictatePrompt = stringResource(R.string.voice_dictate_prompt)
    val dictateLabel = stringResource(R.string.action_voice_dictate_label)
    val dictateDesc = stringResource(R.string.action_voice_dictate)

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) {
                val merged = if (value.isBlank()) spoken else "$value $spoken"
                onValueChange(merged)
            }
        }
    }

    val autofillType = when (autofillHint) {
        AccessibleAutofillHint.EMAIL -> AutofillType.EmailAddress
        AccessibleAutofillHint.PASSWORD -> AutofillType.Password
        AccessibleAutofillHint.NONE -> null
    }
    val autofillTree = LocalAutofillTree.current
    val autofill = LocalAutofill.current
    val autofillNode = androidx.compose.runtime.remember(autofillType, onValueChange) {
        if (autofillType != null) {
            AutofillNode(
                autofillTypes = listOf(autofillType),
                onFill = onValueChange
            )
        } else {
            null
        }
    }

    androidx.compose.runtime.DisposableEffect(autofillTree, autofillNode) {
        if (autofillNode != null) {
            autofillTree += autofillNode
        }
        onDispose {
            if (autofillNode != null) {
                autofillTree.children.remove(autofillNode.id)
            }
        }
    }

    val fieldModifier = modifier
        .fillMaxWidth()
        .semantics {
            if (!errorText.isNullOrBlank()) {
                error(errorText)
            }
        }
        .then(
            if (autofillNode != null) {
                Modifier
                    .onGloballyPositioned { autofillNode.boundingBox = it.boundsInWindow() }
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            autofill?.requestAutofillForNode(autofillNode)
                        } else {
                            autofill?.cancelAutofillForNode(autofillNode)
                        }
                    }
            } else {
                Modifier
            }
        )

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = !errorText.isNullOrBlank(),
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        supportingText = {
            when {
                !errorText.isNullOrBlank() -> Text(
                    text = errorText,
                    color = MaterialTheme.colorScheme.error
                )
                !supportingText.isNullOrBlank() -> Text(supportingText)
            }
        },
        trailingIcon = if (enableVoiceDictation) {
            {
                AccessibleIconButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, dictatePrompt)
                        }
                        runCatching { speechLauncher.launch(intent) }
                            .onFailure { onVoiceDictationUnavailable?.invoke() }
                    },
                    onClickLabel = dictateLabel,
                    contentDescription = dictateDesc
                ) {
                    Icon(imageVector = Icons.Filled.Mic, contentDescription = null)
                }
            }
        } else {
            null
        },
        modifier = fieldModifier
    )
}
