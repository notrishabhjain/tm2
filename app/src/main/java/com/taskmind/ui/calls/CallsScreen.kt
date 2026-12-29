package com.taskmind.ui.calls

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.CallState
import com.taskmind.core.CaptureState
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.EmptyState
import com.taskmind.ui.components.StatusPill
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

/**
 * The call list. Spec 4.5: everything is visible - if a call produced no task,
 * this screen says which stage it stopped at, and offers to try again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsScreen(
    viewModel: CallsViewModel,
    onBack: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenRecordings: () -> Unit = {},
) {
    val calls by viewModel.calls.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        viewModel.clearMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Calls") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::sweepNow) { Text("Check now") }
                    var more by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { more = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            DropdownMenuItem(
                                text = { Text("Recordings") },
                                onClick = {
                                    more = false
                                    onOpenRecordings()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Import a transcript") },
                                onClick = {
                                    more = false
                                    onOpenImport()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (calls.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    title = "No calls yet",
                    body = "TaskMind notices when a call ends and looks for the recording your phone app " +
                        "wrote. If your dialer is not recording calls, nothing will appear here.",
                    icon = Icons.Outlined.Phone,
                )
            }
            return@Scaffold
        }

        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Space.snug),
            verticalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            items(calls, key = { it.record.id }) { row ->
                val call = row.record
                Card(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.edge),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                ) {
                    Column(Modifier.padding(Space.edge)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    call.contactName ?: call.phoneNumber ?: "Unknown number",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${call.direction.name.lowercase().replaceFirstChar { it.uppercase() }} · ${DateFormats.full(call.startTime)}" +
                                        (call.durationSeconds?.let { s -> if (s < 60) " · $s sec" else " · ${s / 60} min" } ?: " · length unknown"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            StatusPill(
                                text = statusLabel(row),
                                ok = row.isSettled,
                            )
                        }

                        call.summary?.let {
                            Spacer(Modifier.height(Space.snug))
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }

                        row.transcript?.takeIf { it.isNotBlank() }?.let { transcript ->
                            Spacer(Modifier.height(Space.snug))
                            Text(
                                transcript.take(400),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        row.error?.takeIf { it.isNotBlank() }?.let { error ->
                            Spacer(Modifier.height(Space.snug))
                            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }

                        if (call.recordingPath == null) {
                            Spacer(Modifier.height(Space.snug))
                            TextButton(onClick = { viewModel.retryDiscovery(call) }) {
                                Text("Look for the recording again")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * What actually happened to this call.
 *
 * The capture wins wherever it has an opinion: it is the row the transcription
 * and extraction pipelines write to, while `call_records.state` stops being
 * updated after discovery. Falling back to the call record covers the window
 * before a capture exists, and manually imported transcripts, which only ever
 * touch the call record.
 */
private fun statusLabel(row: CallRow): String = when (row.captureState) {
    CaptureState.DONE -> "Task created"
    CaptureState.PENDING_EXTRACTION -> "Transcribed - reading for tasks"
    CaptureState.PENDING_TRANSCRIPTION -> "Transcribing"
    CaptureState.AWAITING_SELECTION -> "Queueing"
    CaptureState.BUDGET_HELD -> "Queued"
    CaptureState.BLOCKED_CONFIG -> "Blocked by a provider setting"
    CaptureState.FAILED_PERMANENT -> "Failed"
    CaptureState.REJECTED -> if (row.transcript.isNullOrBlank()) "No recording" else "No task found"
    null -> when (row.record.state) {
        CallState.PENDING_RECORDING -> "Looking for recording"
        CallState.PENDING_TRANSCRIPTION -> "Waiting to transcribe"
        CallState.AWAITING_SELECTION -> "Recording found - queueing"
        CallState.TRANSCRIBED -> "Transcribed"
        CallState.NO_RECORDING -> "No recording"
        CallState.FAILED -> "Failed"
        CallState.DONE -> "Done"
    }
}

/** True once nothing further is going to happen on its own. */
private val CallRow.isSettled: Boolean
    get() = captureState == CaptureState.DONE ||
        captureState == CaptureState.PENDING_EXTRACTION ||
        (captureState == null && (record.state == CallState.TRANSCRIBED || record.state == CallState.DONE))
