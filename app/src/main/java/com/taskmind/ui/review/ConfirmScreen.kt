package com.taskmind.ui.review

import com.taskmind.ui.design.ButtonRow
import com.taskmind.ui.design.Radius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarResult
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.SmartReminder
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.data.repo.ReviewEdit
import com.taskmind.data.repo.TaskRepository
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import com.taskmind.ui.tasks.Swipe
import com.taskmind.ui.tasks.SwipeRow
import com.taskmind.ui.tasks.WhenFields

/**
 * The Confirm tab (v1.55): everything waiting for your yes, and only that.
 *
 * New tasks from messages, calls and email; the ones TaskMind is not sure are
 * tasks; and open tasks a later message suggests are finished. What you said
 * no to is under More, Skipped and dropped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmScreen(
    viewModel: ReviewViewModel,
    onOpenTask: (String) -> Unit = {},
    /** v1.41: the person a card came from opens their page. */
    onOpenPerson: (String) -> Unit = {},
) {
    val pending by viewModel.items.collectAsStateWithLifecycle()
    val newTasks by viewModel.newTasks.collectAsStateWithLifecycle()
    val maybeDone by viewModel.maybeDone.collectAsStateWithLifecycle()
    val justDone by viewModel.justDone.collectAsStateWithLifecycle()
    val stale by viewModel.stale.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val count = newTasks.size + pending.size + maybeDone.size

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        viewModel.clearMessage()
    }
    LaunchedEffect(justDone) {
        val task = justDone ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar("Marked done", actionLabel = "Undo", withDismissAction = true)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDone(task) else viewModel.clearJustDone()
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Space.listBottom),
            verticalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            item(key = "head") {
                Text(
                    if (count == 0) "To confirm" else "To confirm · $count",
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge),
                )
            }
            if (count == 0) {
                item(key = "empty") {
                    Text(
                        "Nothing to confirm. New tasks from your messages, calls and email wait here for your yes.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = Space.step),
                    )
                }
            }
            if (stale.count > 0) {
                item(key = "stale") {
                    StaleBanner(count = stale.count, days = stale.days, onClear = { viewModel.clearStale() })
                }
            }
            if (newTasks.size > 1) {
                item(key = "add-all") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space.edge), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = viewModel::keepAllForLater) { Text("Yes to all new") }
                    }
                }
            }
            items(newTasks, key = { it.id }) { task ->
                // v1.42: swipe right to add it, left when it is not a task.
                SwipeRow(
                    right = Swipe("Yes, add", Icons.Filled.Check, Swipe.Tone.POSITIVE) { viewModel.triage(task, TaskRepository.Triage.LATER) },
                    left = Swipe("No", Icons.Outlined.Delete, Swipe.Tone.DESTRUCTIVE) { viewModel.triage(task, TaskRepository.Triage.DROP) },
                    inset = PaddingValues(horizontal = Space.edge),
                    corner = Radius.card,
                ) {
                    NewTaskCard(
                        task = task,
                        onOpen = { onOpenTask(task.id) },
                        onYes = { viewModel.triage(task, TaskRepository.Triage.LATER) },
                        onNo = { viewModel.triage(task, TaskRepository.Triage.DROP) },
                        onOwner = { mine -> viewModel.setOwner(task, mine) },
                        onOpenPerson = onOpenPerson,
                    )
                }
            }
            items(pending, key = { "maybe-" + it.id }) { item ->
                SwipeRow(
                    right = Swipe("Yes, add", Icons.Filled.Check, Swipe.Tone.POSITIVE) { viewModel.accept(item) },
                    left = Swipe("No", Icons.Outlined.Delete, Swipe.Tone.DESTRUCTIVE) { viewModel.dismiss(item) },
                    inset = PaddingValues(horizontal = Space.edge),
                    corner = Radius.card,
                ) {
                    MaybeCard(
                        item = item,
                        onYes = { viewModel.accept(item) },
                        onEdited = { edit -> viewModel.acceptEdited(item, edit) },
                        onNo = { viewModel.dismiss(item) },
                    )
                }
            }
            if (pending.size > 1) {
                item(key = "drop-these") {
                    TextButton(onClick = viewModel::dropTheRest, modifier = Modifier.padding(horizontal = Space.snug)) {
                        Text("No to all the unsure ones")
                    }
                }
            }
            items(maybeDone, key = { "done-" + it.id }) { task ->
                DoneCard(
                    task = task,
                    onOpen = { onOpenTask(task.id) },
                    onDone = { viewModel.markDone(task) },
                    onStillOpen = { viewModel.stillOpen(task) },
                )
            }
        }
    }
}

/** The white card every question on this screen is asked on. */
@Composable
private fun QuestionCard(onClick: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge)
    val shape = RoundedCornerShape(Radius.card)
    val color = MaterialTheme.colorScheme.surfaceContainerLowest
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.snug), content = content)
    }
    if (onClick == null) {
        Surface(shape = shape, color = color, modifier = modifier, content = body)
    } else {
        Surface(onClick = onClick, shape = shape, color = color, modifier = modifier, content = body)
    }
}

@Composable
private fun Quote(text: String) {
    Text(
        "\u201C$text\u201D",
        style = MaterialTheme.typography.bodyMedium,
        fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Small(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun YesNo(yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = onYes, modifier = Modifier.weight(1f)) { Text(yes) }
        PlainButton(onClick = onNo, modifier = Modifier.weight(1f)) { Text(no) }
    }
}

@Composable
private fun NewTaskCard(
    task: TaskEntity,
    onOpen: () -> Unit,
    onYes: () -> Unit,
    onNo: () -> Unit,
    onOwner: (mine: Boolean) -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    val theirs = com.taskmind.core.WaitingOn.matches(task.title, task.tags)
    val who = com.taskmind.intake.AlertCopy.from(task.sourceType, task.sourceLabel)
    // Only a one-to-one source has a person page to open.
    val person = who?.takeIf { !it.contains(" in ") }
    QuestionCard(onClick = onOpen) {
        Text(task.title, style = MaterialTheme.typography.titleLarge)
        task.evidence?.takeIf { it.isNotBlank() }?.let { Quote(it) }
        Small(
            listOfNotNull(who, com.taskmind.ui.design.captureLine(task)).joinToString(" · "),
            onClick = person?.let { name -> { onOpenPerson(name) } },
        )
        val facts = listOfNotNull(
            task.dueAt?.let { "Due " + DateFormats.due(it).replaceFirstChar { c -> c.lowercase() } },
            "They do it".takeIf { theirs },
            "Not sure who does it".takeIf { com.taskmind.core.Ownership.isUnclear(task.notes) },
        )
        if (facts.isNotEmpty()) {
            Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        YesNo("Yes, add", "No", onYes, onNo)
        // Whose it is: theirs goes to Waiting, mine to your tasks.
        TextButton(onClick = { onOwner(theirs) }) { Text(if (theirs) "It is mine" else "Theirs, I am waiting") }
    }
}

@Composable
private fun MaybeCard(
    item: ReviewItemEntity,
    onYes: () -> Unit,
    onEdited: (ReviewEdit) -> Unit,
    onNo: () -> Unit,
) {
    var showWhy by remember(item.id) { mutableStateOf(false) }
    var editing by remember(item.id) { mutableStateOf(false) }
    QuestionCard(onClick = null) {
        Text("Not sure this is a task", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        Text(item.title, style = MaterialTheme.typography.titleLarge)
        item.evidence?.takeIf { it.isNotBlank() }?.let { Quote(it) }
        Small(
            listOfNotNull(
                item.sourceLabel ?: item.sourceType.name.lowercase(),
                item.dueAt?.let { "due " + DateFormats.due(it).replaceFirstChar { c -> c.lowercase() } },
            ).joinToString(" · "),
        )
        if (showWhy) {
            if (item.sourceText.isNotBlank()) Small(item.sourceText.take(600))
            item.reasoning?.let { Small("Why: $it") }
            Small("Captured " + DateFormats.full(item.occurredAt))
        }
        YesNo("Yes, add", "No", onYes, onNo)
        ButtonRow {
            TextButton(onClick = { editing = true }) { Text("Edit first") }
            if (item.sourceText.isNotBlank() || item.reasoning != null) {
                TextButton(onClick = { showWhy = !showWhy }) { Text(if (showWhy) "Hide the message" else "Show the message") }
            }
        }
    }
    if (editing) {
        EditAndAddSheet(
            item = item,
            onDismiss = { editing = false },
            onAdd = { edit ->
                editing = false
                onEdited(edit)
            },
        )
    }
}

@Composable
private fun DoneCard(task: TaskEntity, onOpen: () -> Unit, onDone: () -> Unit, onStillOpen: () -> Unit) {
    QuestionCard(onClick = onOpen) {
        Text("Looks done. Mark it?", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        Text(task.title, style = MaterialTheme.typography.titleLarge)
        val why = task.notes?.lines()?.lastOrNull { it.endsWith("maybe done?") }?.removeSuffix(" - maybe done?")
        Small(why ?: "A later message suggests this has been taken care of.")
        YesNo("Mark done", "Still open", onDone, onStillOpen)
    }
}

/**
 * "These have been waiting a week. Clear them?"
 *
 * The retention worker does this on its own schedule, so the button is not
 * the only way it happens - it is the way it happens NOW, which is what you
 * want when you open the inbox and find a backlog rather than a decision.
 *
 * It says how many and where they go, because a button that silently empties
 * a queue is one people are right not to press.
 */
@Composable
private fun StaleBanner(count: Int, days: Int, onClear: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.tight),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(com.taskmind.ui.design.Radius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Row(
            Modifier.padding(Space.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.width(Space.step))
            Column(Modifier.weight(1f)) {
                Text(
                    if (count == 1) "1 item has been waiting over $days days" else "$count items have been waiting over $days days",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    "Clearing moves them to Skipped and dropped, where you can still put any of them back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(Modifier.width(Space.step))
            PlainButton(onClick = onClear) { Text("Clear") }
        }
    }
}

/** Correct a candidate's title, date and reminder, then add it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditAndAddSheet(
    item: ReviewItemEntity,
    onDismiss: () -> Unit,
    onAdd: (ReviewEdit) -> Unit,
) {
    var title by remember { mutableStateOf(item.title) }
    var due by remember { mutableStateOf(item.dueAt) }
    var reminder by remember { mutableStateOf(SmartReminder.Choice.SMART) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.card)
                .padding(bottom = Space.breath),
        ) {
            Text("Edit and add", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(Space.edge))
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Task") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.edge))
            WhenFields(
                dueAt = due,
                onDueAt = { due = it },
                reminder = reminder,
                onReminder = { reminder = it },
            )
            Spacer(Modifier.height(Space.card))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.step)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        onAdd(
                            ReviewEdit(
                                title = title.trim(),
                                dueAt = due,
                                reminderAt = SmartReminder.resolve(reminder, due, System.currentTimeMillis()),
                            ),
                        )
                    },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("Add task") }
            }
        }
    }
}
