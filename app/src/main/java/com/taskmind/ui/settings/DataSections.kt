package com.taskmind.ui.settings

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.data.settings.Settings
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.KeyValueRow
import com.taskmind.ui.components.LabeledSwitch
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space

/** The two erase buttons under "Keeping and deleting". */
internal enum class EraseKind(val question: String, val action: String) {
    EVERYTHING("Erase everything?", "Erase everything"),
    CAPTURED("Erase captured content?", "Erase"),
    DROPPED("Delete dropped tasks for good?", "Delete for good"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RetentionSection(
    settings: Settings,
    viewModel: SettingsViewModel,
    busy: Boolean,
    onErase: (EraseKind) -> Unit,
) {
    SectionCard(
        title = "Keeping and deleting",
        subtitle = "Deleting captured content never deletes the tasks that came from it.",
    ) {
        Text("Keep messages, transcripts and recordings for", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
            Settings.RETENTION_CHOICES.forEach { days ->
                FilterChip(
                    selected = settings.retentionDays == days,
                    onClick = { viewModel.setRetentionDays(days) },
                    label = { Text("$days days") },
                )
            }
        }
        LabeledSwitch(
            label = "Delete a recording once it is transcribed",
            checked = settings.deleteRecordingsAfterTranscription,
            onCheckedChange = viewModel::setDeleteRecordings,
        )

        Spacer(Modifier.height(Space.edge))
        Text("Clear unanswered review items after", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
            Settings.REVIEW_EXPIRY_CHOICES.forEach { days ->
                FilterChip(
                    selected = settings.reviewExpiryDays == days,
                    onClick = { viewModel.setReviewExpiryDays(days) },
                    label = { Text(if (days == 0) "Never" else "$days days") },
                )
            }
        }
        Spacer(Modifier.height(Space.snug))
        Text(
            "They move to Inbox \u2192 Dropped rather than being deleted, so one you would " +
                "have accepted can still be put back.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(Space.snug))
        Button(
            onClick = { onErase(EraseKind.EVERYTHING) },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Text("Erase everything") }
        Text(
            "A fresh start: tasks, messages, transcripts, logs and the web copy, in one go. " +
                "Settings and keys stay.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.snug))
        PlainButton(onClick = { onErase(EraseKind.CAPTURED) }, enabled = !busy) {
            Text("Erase messages and transcripts, keep tasks")
        }
        val dropped by viewModel.droppedTasks.collectAsStateWithLifecycle(initialValue = 0)
        if (dropped > 0) {
            Spacer(Modifier.height(Space.snug))
            PlainButton(onClick = { onErase(EraseKind.DROPPED) }, enabled = !busy) {
                Text(if (dropped == 1) "Delete 1 dropped task for good" else "Delete $dropped dropped tasks for good")
            }
        }
    }
}

@Composable
internal fun UpdateSection(settings: Settings, viewModel: SettingsViewModel) {
    SectionCard(
        title = "Updates",
        subtitle = "TaskMind updates itself from its GitHub releases.",
    ) {
        KeyValueRow("Installed", "${com.taskmind.BuildConfig.APP_VERSION_NAME} (${com.taskmind.BuildConfig.APP_VERSION_CODE})")
        LabeledSwitch(
            label = "Check daily on Wi-Fi",
            checked = settings.autoCheckUpdates,
            onCheckedChange = viewModel::setAutoCheckUpdates,
        )
        Text(
            "Downloads are verified against the checksum in the release before anything is installed. " +
                "Is it working? → Check for updates checks right now.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun DataSection(
    viewModel: SettingsViewModel,
    onShareFile: (java.io.File) -> Unit,
    onImport: () -> Unit,
) {
    var exporting by rememberSaveable { mutableStateOf(false) }
    if (exporting) ExportDialog(viewModel, onShareFile, onDismiss = { exporting = false })
    SectionCard(title = "Your data") {
        PlainButton(onClick = { exporting = true }) {
            Text("Export tasks to a file")
        }
        Spacer(Modifier.height(Space.snug))
        PlainButton(onClick = onImport) { Text("Restore from a backup") }
        Spacer(Modifier.height(Space.snug))
        KeyValueRow("Imports", "go through the same checks as everything else, so duplicates are skipped")
        LaunchedEffect(Unit) { viewModel.refreshSafetyCopy() }
        val copyAt by viewModel.safetyCopyAt.collectAsStateWithLifecycle()
        copyAt?.let { at ->
            Spacer(Modifier.height(Space.snug))
            PlainButton(onClick = viewModel::restoreSafetyCopy) { Text("Put back tasks from the safety copy") }
            Text(
                "Made ${DateFormats.full(at)}, before your last import or erase. Only tasks missing now are added.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
