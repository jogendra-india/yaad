package com.example.remind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.remind.data.Note
import com.example.remind.tr

/**
 * Chips for the notes this one points to (by note key), in the order they were listed. Keys with
 * no note on this phone yet are skipped. Tapping a chip opens that note.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelatedNotes(
    keys: List<String>,
    lookup: suspend (List<String>) -> List<Note>,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (keys.isEmpty()) return
    val notes by produceState(initialValue = emptyList<Note>(), keys) {
        val byKey = lookup(keys).associateBy { it.noteKey }
        value = keys.mapNotNull { byKey[it] }
    }
    if (notes.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            tr("Isse jude notes", "Related notes"),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            notes.forEach { note ->
                AssistChip(
                    onClick = { onOpen(note.id) },
                    label = { Text(note.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
            }
        }
    }
}
