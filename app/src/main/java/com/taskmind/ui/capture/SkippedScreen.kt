@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.taskmind.ui.capture

import com.taskmind.core.Missed
import com.taskmind.ui.components.DateFormats
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.SectionHeader
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

/**
 * "Skipped and dropped" (v1.55): messages that did not become tasks.
 *
 * Nothing here needs action, so nothing is counted on a tab. The few that may
 * have been tasks are on top; everything else is one line per reason, opened
 * when you want to look. See [CaptureCheckViewModel].
 */
@Composable
fun SkippedScreen(
    viewModel: CaptureCheckViewModel,
    missed: MissedViewModel,
    onBack: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val missedState by missed.state.collectAsStateWithLifecycle()
    val setAside by viewModel.setAside.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    // Which reasons are opened, and which are opened past their first few.
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(state.message) {
        val text = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.clearMessage()
    }
    LaunchedEffect(missedState.message) {
        val text = missedState.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        missed.clearMessage()
    }

    val picks = missedState.picks
    // A message offered on top is not listed again underneath.
    val picked = picks.map { it.message.id }.toSet()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Skipped and dropped") },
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
                    "Messages that did not become tasks. Nothing here needs action.",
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

            if (picks.isNotEmpty()) {
                item(key = "may-head") {
                    SectionHeader(title = "Looks like it may be a task", action = "None of these", onAction = missed::dismissAll)
                }
                items(picks, key = { "may-" + it.message.id }) { pick ->
                    MayBeRow(pick, onAdd = { missed.add(pick) }, onDismiss = { missed.dismiss(pick) })
                }
            }

            item(key = "else-head") { SectionHeader(title = "Everything else") }

            reason(
                key = "waiting",
                title = "Waiting to be read",
                rows = state.waiting,
                open = open,
                expanded = expanded,
                action = "Read now",
                onAction = viewModel::readAllNow,
                empty = "Nothing waiting. New messages are read within a minute or two.",
                row = { item -> CaptureRow(item, onOpenPerson) },
            )
            if (state.stuck.isNotEmpty()) {
                reason(
                    key = "stuck",
                    title = "Stuck",
                    rows = state.stuck,
                    open = open,
                    expanded = expanded,
                    action = "Try again",
                    onAction = viewModel::readAllNow,
                    row = { item -> CaptureRow(item, onOpenPerson) },
                )
            }
            if (state.failed.isNotEmpty()) {
                reason(
                    key = "failed",
                    title = "Could not be read",
                    rows = state.failed,
                    open = open,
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

            item(key = "aside-head") {
                ReasonRow("Dropped or set aside", setAside.size, open["aside"] == true) { open["aside"] = open["aside"] != true }
            }
            if (open["aside"] == true) {
                if (setAside.isEmpty()) {
                    item(key = "aside-empty") { Note("Nothing dropped.") }
                }
                items(setAside, key = { "a-" + it.id }) { item ->
                    SetAsideRow(
                        item,
                        onAdd = { viewModel.addSetAside(item) },
                        onAskAgain = { viewModel.restore(item) },
                        onOpenPerson = onOpenPerson,
                    )
                }
            }

            reason(
                key = "notask",
                title = "No task found",
                rows = state.noTask.filter { it.id !in picked },
                open = open,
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
            reason(
                key = "skipped",
                title = "Skipped messages",
                rows = state.skipped.filter { it.id !in picked },
                open = open,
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

/** One reason: a line with its count that opens to the messages under it. */
private fun LazyListScope.reason(
    key: String,
    title: String,
    rows: List<CaptureCheckViewModel.Item>,
    open: MutableMap<String, Boolean>,
    expanded: MutableMap<String, Boolean>,
    note: String? = null,
    empty: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    row: @Composable (CaptureCheckViewModel.Item) -> Unit,
) {
    item(key = "$key-head") {
        ReasonRow(title, rows.size, open[key] == true) { open[key] = open[key] != true }
    }
    if (open[key] != true) return
    if (rows.isEmpty()) {
        empty?.let { item(key = "$key-empty") { Note(it) } }
        return
    }
    note?.let { item(key = "$key-note") { Note(it) } }
    if (action != null) {
        item(key = "$key-action") {
            TextButton(onClick = onAction, modifier = Modifier.padding(horizontal = Space.snug)) { Text(action) }
        }
    }
    val all = expanded[key] == true
    items(rows.take(if (all) rows.size else 10), key = { "$key-" + it.id }) { row(it) }
    if (!all && rows.size > 10) {
        item(key = "$key-more") { MoreButton(rows.size - 10) { expanded[key] = true } }
    }
}

@Composable
private fun ReasonRow(title: String, count: Int, isOpen: Boolean, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = Space.edge, vertical = Space.snug),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$title · $count", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(
                if (isOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (isOpen) "Close" else "Open",
                tint = MaterialTheme.colorScheme.outline,
            )
        }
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
                PersonBadge(item.who, size = 32.dp)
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
            )
            if (actions != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.tight)) { actions() }
            }
        }
    }
}

@Composable
private fun SetAsideRow(item: ReviewItemEntity, onAdd: () -> Unit, onAskAgain: () -> Unit, onOpenPerson: (String) -> Unit) {
    val who = com.taskmind.intake.AlertCopy.from(item.sourceType, item.sourceLabel)
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(Modifier.padding(start = Space.edge, end = Space.snug, top = Space.step, bottom = Space.tight)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            val line = listOfNotNull(who, item.reasoning?.take(120)).joinToString(" · ")
            if (line.isNotBlank()) {
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(enabled = who != null && !who.contains(" in ")) { who?.let(onOpenPerson) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                TextButton(onClick = onAdd) { Text("Add as task") }
                TextButton(onClick = onAskAgain) { Text("Ask me again") }
            }
        }
    }
}

@Composable
private fun MayBeRow(pick: Missed.Pick, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val m = pick.message
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(
            Modifier.padding(start = Space.edge, end = Space.edge, top = Space.step, bottom = Space.snug),
            verticalArrangement = Arrangement.spacedBy(Space.tight),
        ) {
            Text(pick.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonBadge(m.sender, size = 32.dp)
                Spacer(Modifier.width(Space.tight))
                Text(
                    listOfNotNull(
                        m.sender + (m.group?.let { " in $it" } ?: ""),
                        RelativeTime.ago(m.at, System.currentTimeMillis()),
                        pick.dueAt?.let { "due " + DateFormats.due(it) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = quiet,
                )
            }
            Text("\"${m.text.trim()}\"", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = quiet)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                Button(onClick = onAdd) { Text("Add as task") }
                PlainButton(onClick = onDismiss) { Text("No") }
            }
        }
    }
}
