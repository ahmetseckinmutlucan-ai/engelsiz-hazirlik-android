package com.engelsizhazirlik.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.engelsizhazirlik.app.R

data class CardActionItem(
    val label: String,
    val onExecute: () -> Unit
)

/**
 * Accessible card combining descendant text into a single focus stop (mergeDescendants = true)
 * and exposing secondary actions both as TalkBack/Jieshuo customActions and via long-press dialog.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccessibleCard(
    summaryDescription: String,
    onClickLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryActions: List<CardActionItem> = emptyList(),
    content: @Composable ColumnScope.() -> Unit
) {
    var showActionsDialog by remember { mutableStateOf(false) }
    val moreActionsLabel = stringResource(R.string.library_more_actions)

    val a11yCustomActions = secondaryActions.map { item ->
        CustomAccessibilityAction(label = item.label) {
            item.onExecute()
            true
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .semantics(mergeDescendants = true) {
                contentDescription = summaryDescription
                if (a11yCustomActions.isNotEmpty()) {
                    customActions = a11yCustomActions
                }
                onClick(label = onClickLabel) {
                    onClick()
                    true
                }
            }
            .combinedClickable(
                role = Role.Button,
                onClickLabel = onClickLabel,
                onLongClickLabel = if (secondaryActions.isNotEmpty()) moreActionsLabel else null,
                onClick = onClick,
                onLongClick = if (secondaryActions.isNotEmpty()) {
                    { showActionsDialog = true }
                } else {
                    null
                }
            ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content
        )
    }

    if (showActionsDialog && secondaryActions.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showActionsDialog = false },
            title = { Text(moreActionsLabel) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    secondaryActions.forEach { action ->
                        AccessibleOutlinedButton(
                            onClick = {
                                showActionsDialog = false
                                action.onExecute()
                            },
                            onClickLabel = action.label,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(action.label)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                AccessibleTextButton(
                    onClick = { showActionsDialog = false },
                    onClickLabel = stringResource(R.string.close_click_label)
                ) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}
