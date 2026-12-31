package com.engelsizhazirlik.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.engelsizhazirlik.app.R

@Composable
fun AccessibleButton(
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .semantics {
                onClick(label = onClickLabel) {
                    if (enabled) onClick()
                    enabled
                }
            },
        content = content
    )
}

@Composable
fun AccessibleOutlinedButton(
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .semantics {
                onClick(label = onClickLabel) {
                    if (enabled) onClick()
                    enabled
                }
            },
        content = content
    )
}

@Composable
fun AccessibleTextButton(
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .semantics {
                onClick(label = onClickLabel) {
                    if (enabled) onClick()
                    enabled
                }
            },
        content = content
    )
}

@Composable
fun AccessibleIconButton(
    onClick: () -> Unit,
    onClickLabel: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .semantics {
                this.contentDescription = contentDescription
                onClick(label = onClickLabel) {
                    if (enabled) onClick()
                    enabled
                }
            },
        content = content
    )
}

enum class OptionVisualFeedback {
    NONE,
    CORRECT,
    WRONG
}

/**
 * Full-width >= 56dp accessible multiple-choice button exposing spokenText via
 * SemanticsProperties.Text, non-color-only icons, selection stateDescription, and explicit onClickLabel.
 */
@Composable
fun AccessibleOptionButton(
    label: String,
    displayText: String,
    spokenText: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    feedback: OptionVisualFeedback = OptionVisualFeedback.NONE
) {
    val clickLabel = stringResource(R.string.quiz_option_click, label)
    val stateDesc = when (feedback) {
        OptionVisualFeedback.CORRECT -> stringResource(R.string.quiz_option_correct_state)
        OptionVisualFeedback.WRONG -> stringResource(R.string.quiz_option_wrong_state)
        OptionVisualFeedback.NONE -> if (isSelected) {
            stringResource(R.string.state_selected)
        } else {
            stringResource(R.string.state_not_selected)
        }
    }
    val spokenPrefix = stringResource(R.string.quiz_option_prefix, label, spokenText)

    val containerColor = when (feedback) {
        OptionVisualFeedback.CORRECT -> MaterialTheme.colorScheme.secondaryContainer
        OptionVisualFeedback.WRONG -> MaterialTheme.colorScheme.errorContainer
        OptionVisualFeedback.NONE -> if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        }
    }
    val contentColor = when (feedback) {
        OptionVisualFeedback.CORRECT -> MaterialTheme.colorScheme.onSecondaryContainer
        OptionVisualFeedback.WRONG -> MaterialTheme.colorScheme.onErrorContainer
        OptionVisualFeedback.NONE -> if (isSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    }
    val borderColor = when (feedback) {
        OptionVisualFeedback.CORRECT -> MaterialTheme.colorScheme.secondary
        OptionVisualFeedback.WRONG -> MaterialTheme.colorScheme.error
        OptionVisualFeedback.NONE -> if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline
        }
    }
    val icon = when (feedback) {
        OptionVisualFeedback.CORRECT -> Icons.Filled.CheckCircle
        OptionVisualFeedback.WRONG -> Icons.Filled.Cancel
        OptionVisualFeedback.NONE -> if (isSelected) {
            Icons.Filled.RadioButtonChecked
        } else {
            Icons.Filled.RadioButtonUnchecked
        }
    }

    Surface(
        onClick = onClick,
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = if (isSelected || feedback != OptionVisualFeedback.NONE) 2.5.dp else 1.dp, color = borderColor),
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .heightIn(min = 56.dp)
            .clearAndSetSemantics {
                role = Role.RadioButton
                selected = isSelected
                stateDescription = stateDesc
                @Suppress("DEPRECATION")
                text = AnnotatedString(spokenPrefix)
                onClick(label = clickLabel) {
                    onClick()
                    true
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor
            )
            Text(
                text = "$label) ",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
            Text(
                text = buildUnderlinedAnnotatedString(displayText),
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
