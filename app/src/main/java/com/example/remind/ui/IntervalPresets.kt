package com.example.remind.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.remind.data.Scheduler
import com.example.remind.tr

/** One-tap repeat schedules under a "days" field; the chosen one is highlighted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntervalPresetChips(text: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val current = Scheduler.parseIntervals(text)
    FlowRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Scheduler.PRESETS.forEach { preset ->
            FilterChip(
                selected = current == preset.days,
                onClick = { onPick(Scheduler.formatIntervals(preset.days)) },
                label = { Text(tr(preset.hinglish, preset.english)) },
            )
        }
    }
}
