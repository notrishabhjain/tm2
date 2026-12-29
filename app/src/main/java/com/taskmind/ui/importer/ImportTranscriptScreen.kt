package com.taskmind.ui.importer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.ui.braindump.BrainDumpSheet
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space

/**
 * Spec 11.4 - Import transcript.
 *
 * The HyperOS Recorder transcribes calls well in Hindi but cannot be automated:
 * no share action, no export, no readable file. Rather than driving its UI with
 * an AccessibilityService - which breaks on every Recorder update and demands a
 * permission that reads every screen the user sees - TaskMind makes the one
 * manual paste as useful as possible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportTranscriptScreen(
    viewModel: ImportViewModel,
    onBack: () -> Unit,
    /** Text shared into TaskMind from another app, used instead of the clipboard. */
    initialText: String? = null,
    /** Screenshots shared in; their words are read on the phone. */
    initialImages: List<android.net.Uri> = emptyList(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var asList by remember { mutableStateOf(false) }
    LaunchedEffect(initialImages) { viewModel.readImages(context, initialImages) }
    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ScreenshotReaderLimit),
    ) { uris -> viewModel.readImages(context, uris) }
    if (asList) {
        BrainDumpSheet(
            initialText = state.text,
            onDismiss = { asList = false },
            onAdded = {
                asList = false
                onBack()
            },
        )
    }

    // Keyed on the text, so a second share while this screen is open replaces
    // the first rather than being ignored.
    LaunchedEffect(initialText) {
        if (initialText.isNullOrBlank()) viewModel.readClipboard(context) else viewModel.setText(initialText)
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(if (state.fromScreenshots) "Screenshots" else "Import") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp),
        ) {
            SectionCard(title = "How to get a transcript") {
                Text(
                    "Open the Recorder app, tap the call recording, choose Show text, pick Hindi, wait for " +
                        "it to finish, then tap the three dots and Copy.\n\n" +
                        "Come back here and it will already be pasted.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            SectionCard(
                title = "Transcript",
                subtitle = if (state.prefilledFromClipboard) "Pasted from your clipboard." else null,
            ) {
                OutlinedTextField(
                    value = state.text,
                    onValueChange = { viewModel.setText(it) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 8,
                    placeholder = { Text("Paste the transcript here") },
                )
                state.parsed?.let { parsed ->
                    Spacer(Modifier.height(Space.snug))
                    Text(
                        if (parsed.diarised) {
                            "Recognised ${parsed.turns.size} speaker turns. Timestamps are removed; the " +
                                "speaker labels are kept, because who said it changes what it means."
                        } else {
                            "No speaker labels found. That is fine - it will be read as plain text, with " +
                                "slightly lower confidence."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.recentCalls.isNotEmpty()) {
                SectionCard(
                    title = "Attach to a call",
                    subtitle = "Optional, but it gives the tasks the right caller and the right date for " +
                        "\"kal\" and \"parso\".",
                ) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    ) {
                        FilterChip(
                            selected = state.attachToCallId == null,
                            onClick = { viewModel.attachTo(null) },
                            label = { Text("Not a call") },
                        )
                        state.recentCalls.forEach { call ->
                            FilterChip(
                                selected = state.attachToCallId == call.id,
                                onClick = { viewModel.attachTo(call.id) },
                                label = {
                                    Text(
                                        "${call.contactName ?: call.phoneNumber ?: "Unknown"} " +
                                            DateFormats.due(call.startTime),
                                    )
                                },
                            )
                        }
                    }
                }
            }

            Column(Modifier.padding(Space.edge)) {
                // A chat read on the laptop, an email, a photo of a whiteboard:
                // the words are read here on the phone, then searched for tasks.
                PlainButton(
                    onClick = {
                        pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !state.busy && !state.reading,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (state.reading) "Reading screenshots\u2026" else "Read screenshots instead") }
                Spacer(Modifier.height(Space.snug))
                Button(
                    onClick = viewModel::import,
                    enabled = state.text.isNotBlank() && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.busy) "Importing..." else "Find tasks in this")
                }
                Spacer(Modifier.height(Space.snug))
                // A list shared or pasted from another app - Keep, Google
                // Tasks, a notes file - is the user's own to-dos, not a
                // conversation: every line is a task, no judging.
                PlainButton(
                    onClick = { asList = true },
                    enabled = state.text.isNotBlank() && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("It's my to-do list - add each item") }
                Spacer(Modifier.height(Space.snug))
                Text(
                    "The transcript is sent to your configured provider, the same as any other capture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Normal,
                )
            }
        }
    }
}

private const val ScreenshotReaderLimit = com.taskmind.capture.ScreenshotReader.MAX_IMAGES
