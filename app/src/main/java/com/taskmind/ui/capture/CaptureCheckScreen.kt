@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.taskmind.ui.capture

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.CapturePulse
import com.taskmind.core.RelativeTime
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.SectionHeader
import com.taskmind.ui.design.Space

/**
 * "Not yet tasks" (v1.41): what TaskMind has that is not on your list, and
 * why, with one tap to recover each. See [CaptureCheckViewModel].
 */
@Composable
fun CaptureCheckScreen(
    viewModel: CaptureCheckViewModel,
    onBack: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val setAside by viewModel.setAside.collectAsStateWithLifecycle()
    val maybes by viewModel.maybes.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    // Which sections are opened past their first few rows.
    val expanded = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(state.message) {
        val text = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.clearMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Not yet tasks") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = Space.listBottom),
        ) {
            item(key = "intro") {
                Text(
                    "Everything TaskMind has read in the last few days that is not on your list, and why. " +
                        "Nothing here is lost: each one can be read again or made into a task.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = Space.snug),
                )
            }

            state.problem?.let { problem ->
                item(key = "problem") {
                    ProblemCard(problem) {
                        when (problem.action) {
                            CapturePulse.Action.FIX_NOTIFICATION_ACCESS -> runCatching {
                                context.startActivity(
                                    com.taskmind.capture.NotificationCaptureService.settingsIntent()
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            CapturePulse.Action.RETRY_NOW -> viewModel.readAllNow()
                            CapturePulse.Action.OPEN_HEALTH -> onOpenHealth()
                            CapturePulse.Action.OPEN_PRIVACY, CapturePulse.Action.OPEN_PROVIDERS -> onOpenSettings()
                        }
                    }
                }
            }

            // Quick links to what is already waiting for a decision.
            item(key = "links") {
                Column(Modifier.padding(horizontal = Space.edge, vertical = Space.snug), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
                    LinkRow(
                        title = if (maybes == 1) "1 maybe to decide" else "$maybes maybes to decide",
                        body = "Found, but not sure enough to add without you.",
                        onClick = onOpenInbox,
                    )
                }
            }

            section(
                key = "waiting",
                title = "Waiting to be read",
                rows = state.waiting,
                expanded = expanded,
                action = if (state.waiting.isNotEmpty()) "Read now" else null,
                onAction = viewModel::readAllNow,
                empty = "Nothing waiting. New messages are read within a minute or two.",
                row = { item -> CaptureRow(item, onOpenPerson) },
            )
            if (state.stuck.isNotEmpty()) {
                section(
                    key = "stuck",
                    title = "Stuck",
                    rows = state.stuck,
                    expanded = expanded,
                    action = "Try again",
                    onAction = viewModel::readAllNow,
                    row = { item -> CaptureRow(item, onOpenPerson) },
                )
            }
            if (state.failed.isNotEmpty()) {
                section(
                    key = "failed",
                    title = "Could not be read",
                    rows = state.failed,
                    expanded = expanded,
                    action = "Try all again",
                    onAction = viewModel::retryAllFailed,
                    row = { item ->
                        CaptureRow(item, onOpenPerson) {
                            TextButton(onClick = { viewModel.readAgain(item) }) { Text("Try again") }
                        }
                    },
                )
            }

            if (setAside.isNotEmpty()) {
                item(key = "aside-head") {
                    SectionHeader(title = "Set aside", note = "${setAside.size}", action = "Open", onAction = onOpenInbox)
                }
                item(key = "aside-note") { Note("Found but judged probably not a task. Add any that are.") }
                items(setAside.take(if (expanded["aside"] == true) 30 else 4), key = { "a-" + it.id }) { item ->
                    SetAsideRow(item, onAdd = { viewModel.addSetAside(item) }, onOpenPerson = onOpenPerson)
                }
                if (setAside.size > 4 && expanded["aside"] != true) {
                    item(key = "aside-more") { MoreButton(setAside.size - 4) { expanded["aside"] = true } }
                }
            }

            section(
                key = "notask",
                title = "Read, no task found",
                rows = state.noTask,
                expanded = expanded,
                note = "The AI read these and saw no task. If it missed one, make it a task.",
                empty = "None in the last three days.",
                row = { item ->
                    CaptureRow(item, onOpenPerson) {
                        TextButton(onClick = { viewModel.makeTask(item) }) { Text("Make it a task") }
                        TextButton(onClick = { viewModel.readAgain(item) }) { Text("Read again") }
                    }
                },
            )
            section(
                key = "skipped",
                title = "Skipped by the filter",
                rows = state.skipped,
                expanded = expanded,
                note = "Group messages that did not name you, and very short ones, are not sent to the AI. Read any that matter.",
                empty = "None in the last three days.",
                row = { item ->
                    CaptureRow(item, onOpenPerson) {
                        TextButton(onClick = { viewModel.readAgain(item) }) { Text("Read it") }
                        TextButton(onClick = { viewModel.makeTask(item) }) { Text("Make it a task") }
                    }
                },
            )
        }
    }
}

/** A titled list of captures: four rows, then "show more". */
private fun LazyListScope.section(
    key: String,
    title: String,
    rows: List<CaptureCheckViewModel.Item>,
    expanded: MutableMap<String, Boolean>,
    note: String? = null,
    empty: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    row: @Composable (CaptureCheckViewModel.Item) -> Unit,
) {
    item(key = "$key-head") {
        SectionHeader(title = title, note = if (rows.isEmpty()) null else "${rows.size}", action = action, onAction = onAction)
    }
    note?.let { item(key = "$key-note") { Note(it) } }
    if (rows.isEmpty()) {
        empty?.let { item(key = "$key-empty") { Note(it) } }
        return
    }
    val open = expanded[key] == true
    items(rows.take(if (open) rows.size else 4), key = { "$key-" + it.id }) { row(it) }
    if (!open && rows.size > 4) {
        item(key = "$key-more") { MoreButton(rows.size - 4) { expanded[key] = true } }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = Space.edge + Space.tight, end = Space.edge, bottom = Space.snug),
    )
}

@Composable
private fun MoreButton(count: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(horizontal = Space.snug)) { Text("Show $count more") }
}

@Composable
private fun ProblemCard(problem: CapturePulse.Problem, onAction: () -> Unit) {
    Surface(
        onClick = onAction,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text(problem.title, style = MaterialTheme.typography.titleMedium)
            Text(problem.body, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) { Text(problem.actionLabel) }
        }
    }
}

@Composable
private fun LinkRow(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = Space.edge, vertical = Space.step), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** One message: who, when, what it said, why it is here, and what to do. */
@Composable
private fun CaptureRow(
    item: CaptureCheckViewModel.Item,
    onOpenPerson: (String) -> Unit,
    actions: (@Composable () -> Unit)? = null,
) {
    val person = item.who.removePrefix("You to ").substringBefore(" in ").takeIf { it.isNotBlank() && it != "A message" && it != "A call" && it != "An email" }
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(Modifier.padding(start = Space.edge, end = Space.snug, top = Space.step, bottom = if (actions == null) Space.step else Space.tight)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clickable(enabled = person != null) { person?.let(onOpenPerson) },
            ) {
                PersonBadge(item.who, size = 28.dp)
                Spacer(Modifier.width(Space.snug))
                Text(item.who, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(
                    " · " + RelativeTime.ago(item.at, System.currentTimeMillis()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (item.text.isNotBlank()) {
                Spacer(Modifier.padding(top = Space.tight))
                Text(item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            Text(
                item.reason,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = Space.tight),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (actions != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.tight)) { actions() }
            }
        }
    }
}

@Composable
private fun SetAsideRow(item: ReviewItemEntity, onAdd: () -> Unit, onOpenPerson: (String) -> Unit) {
    val who = com.taskmind.intake.AlertCopy.from(item.sourceType, item.sourceLabel)
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Row(Modifier.padding(start = Space.edge, end = Space.snug, top = Space.step, bottom = Space.step), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(who, item.reasoning?.take(120)).joinToString(" · ")
                if (line.isNotBlank()) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = who != null && !who.contains(" in ")) { who?.let(onOpenPerson) },
                    )
                }
            }
            FilledTonalButton(onClick = onAdd) { Text("Add") }
        }
    }
}
