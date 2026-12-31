@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.taskmind.core.DateResolver
import com.taskmind.core.ExportFilter
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Range(val label: String, val days: Int?) {
    ALL("Everything", null),
    TODAY("Today", 1),
    WEEK("Last 7 days", 7),
    MONTH("Last 30 days", 30),
    CHOSEN("Choose dates", null),
}

private val dayLabel = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** Which tasks to export, and whether to save the .json file or share it. */
@Composable
internal fun ExportDialog(viewModel: SettingsViewModel, onShareFile: (File) -> Unit, onDismiss: () -> Unit) {
    var range by rememberSaveable { mutableStateOf(Range.ALL) }
    var field by rememberSaveable { mutableStateOf(ExportFilter.Field.ADDED) }
    var from by rememberSaveable { mutableStateOf<Long?>(null) }
    var to by rememberSaveable { mutableStateOf<Long?>(null) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // true: from, false: to

    val today = LocalDate.now(DateResolver.IST)
    val filter = when (range) {
        Range.ALL -> ExportFilter()
        Range.CHOSEN -> ExportFilter(field, from?.let(LocalDate::ofEpochDay), to?.let(LocalDate::ofEpochDay))
        else -> ExportFilter.lastDays(range.days!!, today, field)
    }
    var count by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(filter) { count = viewModel.countExport(filter) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            viewModel.saveExport(uri, filter)
            onDismiss()
        }
    }
    val fileName = "taskmind-$today.json"
    val ready = (count ?: 0) > 0 && (range != Range.CHOSEN || !filter.everything)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export tasks") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    Range.entries.forEach { r ->
                        FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r.label) })
                    }
                }
                if (range != Range.ALL) {
                    Text("Go by the date each task was", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                        ExportFilter.Field.entries.forEach { f ->
                            FilterChip(selected = field == f, onClick = { field = f }, label = { Text(f.label) })
                        }
                    }
                }
                if (range == Range.CHOSEN) {
                    PlainButton(onClick = { picking = true }) {
                        Text("From: " + (from?.let { LocalDate.ofEpochDay(it).format(dayLabel) } ?: "the start"))
                    }
                    PlainButton(onClick = { picking = false }) {
                        Text("To: " + (to?.let { LocalDate.ofEpochDay(it).format(dayLabel) } ?: "no end"))
                    }
                }
                Text(
                    when (val n = count) {
                        null -> "Counting..."
                        1 -> "1 task"
                        else -> "$n tasks"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { save.launch(fileName) }, enabled = ready) { Text("Save to phone") }
                PlainButton(
                    onClick = {
                        viewModel.shareExport(filter, fileName) {
                            onShareFile(it)
                            onDismiss()
                        }
                    },
                    enabled = ready,
                ) { Text("Share the file") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )

    picking?.let { isFrom ->
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    // The picker answers in UTC midnight of the day tapped.
                    state.selectedDateMillis?.let {
                        val day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        if (isFrom) from = day else to = day
                    }
                    picking = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}
