package com.engelsizhazirlik.app.ui.screens.quiz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.ui.components.AccessibleCard
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.accessibleCollection
import com.engelsizhazirlik.app.ui.components.accessibleCollectionItem

data class QuestionMapItemUi(
    val index: Int,
    val questionNumber: Int,
    val selectedOptionLabel: String?,
    val isFlagged: Boolean
)

/**
 * Single-focus list dialog for jumping quickly in 60-120 question exams:
 * "Soru 14, boş", "Soru 15, C işaretli", "Soru 16, sonra bak işaretli".
 */
@Composable
fun QuestionMapDialog(
    items: List<QuestionMapItemUi>,
    onSelectQuestion: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogPaneTitle = stringResource(R.string.pane_question_map)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { paneTitle = dialogPaneTitle },
        title = {
            Text(
                text = stringResource(R.string.quiz_goto_map),
                modifier = Modifier.semantics { heading() }
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .accessibleCollection(items.size),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(items, key = { _, item -> item.index }) { rowIndex, item ->
                    val description = when {
                        item.selectedOptionLabel != null && item.isFlagged ->
                            stringResource(R.string.map_item_answered_flagged, item.questionNumber, item.selectedOptionLabel)
                        item.selectedOptionLabel != null ->
                            stringResource(R.string.map_item_answered, item.questionNumber, item.selectedOptionLabel)
                        item.isFlagged ->
                            stringResource(R.string.map_item_flagged, item.questionNumber)
                        else ->
                            stringResource(R.string.map_item_blank, item.questionNumber)
                    }
                    AccessibleCard(
                        summaryDescription = description,
                        onClickLabel = stringResource(R.string.map_item_click, item.questionNumber),
                        onClick = {
                            onSelectQuestion(item.index)
                            onDismiss()
                        },
                        modifier = Modifier.accessibleCollectionItem(rowIndex)
                    ) {
                        Text(description)
                    }
                }
            }
        },
        confirmButton = {
            AccessibleTextButton(
                onClick = onDismiss,
                onClickLabel = stringResource(R.string.close_click_label)
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}
