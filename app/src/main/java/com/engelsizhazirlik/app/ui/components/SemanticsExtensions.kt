package com.engelsizhazirlik.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

fun Modifier.accessibleCollection(itemCount: Int): Modifier = semantics {
    collectionInfo = CollectionInfo(rowCount = itemCount, columnCount = 1)
}

fun Modifier.accessibleCollectionItem(rowIndex: Int): Modifier = semantics {
    collectionItemInfo = CollectionItemInfo(
        rowIndex = rowIndex,
        rowSpan = 1,
        columnIndex = 0,
        columnSpan = 1
    )
}

@Composable
fun LiveAnnouncementBanner(
    message: String,
    modifier: Modifier = Modifier,
    isAssertive: Boolean = false,
    isError: Boolean = false
) {
    val bgColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        isAssertive -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val fgColor = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isAssertive -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                liveRegion = if (isAssertive) LiveRegionMode.Assertive else LiveRegionMode.Polite
            },
        color = bgColor,
        shape = MaterialTheme.shapes.medium
    ) {
        Text(
            text = message,
            color = fgColor,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(14.dp)
        )
    }
}
