package com.taskmind.ui.review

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.taskmind.ui.braindump.BrainDumpSheet
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.EmptyState
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import com.taskmind.ui.tasks.Swipe
import com.taskmind.ui.tasks.SwipeRow
import com.taskmind.ui.tasks.WhenFields

/**
 * Spec 14.2 / 16 - the review inbox.
 *
 * Everything here scored between the two thresholds: real enough to keep, not
 * certain enough to assert. Principle 2 says when uncertain, ask rather than
 * assert, and this screen is the asking.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel,
    onBack: () -> Unit,
    onOpenTask: (String) -> Unit = {},
    /** v1.41: the person a card came from opens their page. */
    onOpenPerson: (String) -> Unit = {},
    /** v1.50: messages that were not made tasks and may have been. */
    onOpenMissed: () -> Unit = {},
) {
    val pending by viewModel.items.collectAsStateWithLifecycle()
    val dismissed by viewModel.dismissed.collectAsStateWithLifecycle()
    val newTasks by viewModel.newTasks.collectAsStateWithLifecycle()
    val stale by viewModel.stale.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val askBar by viewModel.askBar.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // v1.48: one list of decisions - new tasks, then the ones TaskMind was not
    // sure of - and beside it only what was dropped.
    var showingDismissed by remember { mutableStateOf(false) }
    val toDecide = newTasks.size + pending.size
    val items = if (showingDismissed) dismissed else pending
    var dumping by remember { mutableStateOf(false) }

    if (dumping) {
        BrainDumpSheet(
            onDismiss = { dumping = false },
            onAdded = { n ->
                dumping = false
                viewModel.say(if (n == 1) "Added 1 task" else "Added $n tasks")
            },
        )
    }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        viewModel.clearMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Inbox") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { dumping = true }) {
                        Icon(Icons.Filled.Mic, contentDescription = null)
                        Text(" Brain dump")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.edge, vertical = Space.snug),
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                FilterChip(
                    selected = !showingDismissed,
                    onClick = { showingDismissed = false },
                    label = { Text(if (toDecide == 0) "To decide" else "To decide ($toDecide)") },
                )
                FilterChip(
                    selected = showingDismissed,
                    onClick = { showingDismissed = true },
                    label = { Text("Dropped") },
                )
            }

            // Only on the waiting tab, and only when there is something to
            // clear. A button that says "0 items" is furniture.
            if (!showingDismissed && stale.count > 0) {
                StaleBanner(
                    count = stale.count,
                    days = stale.days,
                    onClear = { viewModel.clearStale() },
                )
            }

            if (showingDismissed && dismissed.isEmpty()) {
                EmptyState(
                    title = "Nothing dropped",
                    body = "Candidates you said no to appear here, and so do ones TaskMind dismissed " +
                        "for you after nobody answered them for a week. Either can be put back.",
                    icon = Icons.Outlined.Inbox,
                )
                return@Column
            }
            if (!showingDismissed && toDecide == 0) {
                EmptyState(
                    title = "Nothing to decide",
                    body = "Tasks TaskMind captures from messages, calls and email land here for one " +
                        "decision each. Got something on your mind? Use Brain dump.",
                    icon = Icons.Outlined.Inbox,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.snug, Alignment.CenterHorizontally)) {
                    PlainButton(onClick = { dumping = true }) { Text("Brain dump") }
                    TextButton(onClick = onOpenMissed) { Text("Did I miss anything?") }
                }
                return@Column
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                if (!showingDismissed) {
                    newItems(
                        tasks = newTasks,
                        onTriage = viewModel::triage,
                        onOwner = viewModel::setOwner,
                        onOpenPerson = onOpenPerson,
                        onKeepAll = viewModel::keepAllForLater,
                        onOpen = onOpenTask,
                    )
                    if (pending.isNotEmpty()) {
                        item(key = "not-sure") {
                            Row(
                                Modifier.fillMaxWidth().padding(start = Space.edge, end = Space.step),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Not sure these are tasks",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::dropTheRest) { Text("Drop these") }
                            }
                        }
                    }
                }
                items(items, key = { it.id }) { item ->
                    // v1.42: swipe right to add (or put back), left to dismiss.
                    SwipeRow(
                        right = if (showingDismissed) {
                            Swipe("Put back", Icons.Outlined.Restore, Swipe.Tone.NEUTRAL) { viewModel.restore(item) }
                        } else {
                            Swipe("Add", Icons.Filled.Check, Swipe.Tone.POSITIVE) { viewModel.accept(item) }
                        },
                        left = if (showingDismissed) {
                            null
                        } else {
                            Swipe("Dismiss", Icons.Outlined.Delete, Swipe.Tone.DESTRUCTIVE) { viewModel.dismiss(item) }
                        },
                        inset = PaddingValues(horizontal = Space.edge),
                        corner = com.taskmind.ui.design.Radius.card,
                    ) {
                        ReviewCard(
                            item = item,
                            askBar = askBar,
                            showingDismissed = showingDismissed,
                            onAccept = { viewModel.accept(item) },
                            onAcceptEdited = { edit -> viewModel.acceptEdited(item, edit) },
                            onDismiss = { viewModel.dismiss(item) },
                            onRestore = { viewModel.restore(item) },
                        )
                    }
                }
                if (!showingDismissed) {
                    item(key = "missed") {
                        TextButton(onClick = onOpenMissed, modifier = Modifier.padding(horizontal = Space.snug)) { Text("Did I miss anything?") }
                    }
                }
            }
        }
    }
}

/**
 * Captured tasks waiting for a decision. Inbox-first: nothing captured reaches
 * the list until it is sent to Today or kept for Later here.
 */
@OptIn(ExperimentalMaterial3Api::class)
private fun androidx.compose.foundation.lazy.LazyListScope.newItems(
    tasks: List<TaskEntity>,
    onTriage: (TaskEntity, TaskRepository.Triage) -> Unit,
    /** v1.39: "Theirs" turns it into a Waiting on task; "Mine" the other way. */
    onOwner: (TaskEntity, Boolean) -> Unit,
    onOpenPerson: (String) -> Unit,
    onKeepAll: () -> Unit,
    onOpen: (String) -> Unit,
) {
        if (tasks.size > 1) {
            item(key = "keep-all") {
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.edge), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onKeepAll) { Text("Keep all for later") }
                }
            }
        }
        items(tasks, key = { it.id }) { task ->
            // v1.42: swipe right to add it to the list, left to drop it.
            SwipeRow(
                right = Swipe("Add to list", Icons.Filled.Check, Swipe.Tone.POSITIVE) { onTriage(task, TaskRepository.Triage.LATER) },
                left = Swipe("Drop", Icons.Outlined.Delete, Swipe.Tone.DESTRUCTIVE) { onTriage(task, TaskRepository.Triage.DROP) },
                inset = PaddingValues(horizontal = Space.edge),
                corner = com.taskmind.ui.design.Radius.card,
            ) {
            Card(
                onClick = { onOpen(task.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.edge),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(com.taskmind.ui.design.Radius.card),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            ) {
                Column(Modifier.padding(Space.edge)) {
                    // v1.40: who said it, where and when, with their badge, as on Today.
                    val who = com.taskmind.intake.AlertCopy.from(task.sourceType, task.sourceLabel)
                    val person = who?.takeIf { !it.contains(" in ") }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = person != null, onClickLabel = "Open $who") { person?.let(onOpenPerson) },
                    ) {
                        if (who != null) {
                            com.taskmind.ui.design.PersonBadge(who, size = 32.dp)
                            Spacer(Modifier.width(Space.snug))
                            Text(who, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                        }
                        Text(
                            (if (who != null) " \u00b7 " else "") + com.taskmind.ui.design.captureLine(task),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(Space.step))
                    Text(task.title, style = MaterialTheme.typography.titleLarge)
                    val facts = listOfNotNull(
                        task.dueAt?.let { "Due ${DateFormats.due(it).replaceFirstChar { c -> c.lowercase() }}" },
                        task.area,
                    )
                    if (facts.isNotEmpty()) {
                        Spacer(Modifier.height(Space.snug))
                        Text(
                            facts.joinToString("  \u00b7  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    task.evidence?.let { evidence ->
                        Spacer(Modifier.height(Space.snug))
                        Text(
                            "\u201C$evidence\u201D",
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val theirs = com.taskmind.core.WaitingOn.matches(task.title, task.tags)
                    if (com.taskmind.core.Ownership.isUnclear(task.notes)) {
                        Spacer(Modifier.height(Space.snug))
                        Text(
                            if (theirs) "Not sure who does this. If it is yours, tap Mine." else "Not sure who does this. If it is theirs, tap Theirs.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Spacer(Modifier.height(Space.step))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { onTriage(task, TaskRepository.Triage.TODAY) }, modifier = Modifier.weight(1f)) { Text("Today") }
                        com.taskmind.ui.design.PlainButton(onClick = { onTriage(task, TaskRepository.Triage.LATER) }, modifier = Modifier.weight(1f)) {
                            Text("Later")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onOwner(task, theirs) }, modifier = Modifier.weight(1f)) { Text(if (theirs) "Mine" else "Theirs") }
                        TextButton(onClick = { onTriage(task, TaskRepository.Triage.DROP) }, modifier = Modifier.weight(1f)) { Text("Drop") }
                    }
                }
            }
            }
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
                    "Clearing moves them to Dismissed, where you can still put any of them back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(Modifier.width(Space.step))
            PlainButton(onClick = onClear) { Text("Clear") }
        }
    }
}

/**
 * One candidate: what it is, the words that prompted it, and the decision.
 *
 * The full source message and the model's reasoning are one tap away rather
 * than always open. They are what you check when the quote is not enough,
 * and with them always open, three cards filled the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewCard(
    item: ReviewItemEntity,
    /** The review threshold from Settings (v1.43): green at or above it. */
    askBar: Double = 0.5,
    showingDismissed: Boolean,
    onAccept: () -> Unit,
    onAcceptEdited: (ReviewEdit) -> Unit,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
) {
    var showWhy by remember(item.id) { mutableStateOf(false) }
    var editing by remember(item.id) { mutableStateOf(false) }

    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(com.taskmind.ui.design.Radius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(Space.edge)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                item.confidence?.let {
                    Spacer(Modifier.width(Space.snug))
                    com.taskmind.ui.design.Pill(
                        "%.0f%% sure".format(it * 100),
                        container = if (it >= askBar) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.tertiaryContainer,
                        content = if (it >= askBar) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(Space.snug))
            Text(
                listOfNotNull(
                    item.sourceLabel ?: item.sourceType.name.lowercase(),
                    item.dueAt?.let { "due ${DateFormats.due(it).replaceFirstChar { c -> c.lowercase() }}" },
                ).joinToString("  \u00b7  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            item.evidence?.let { evidence ->
                Spacer(Modifier.height(Space.step))
                Text(
                    "\u201C$evidence\u201D",
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                )
            }

            if (item.sourceText.isNotBlank() || item.reasoning != null) {
                TextButton(onClick = { showWhy = !showWhy }) {
                    Text(if (showWhy) "Hide the message" else "Show the message and why")
                }
                if (showWhy) {
                    if (item.sourceText.isNotBlank()) {
                        Text(
                            item.sourceText.take(600),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item.reasoning?.let { reasoning ->
                        Spacer(Modifier.height(Space.snug))
                        Text(
                            "Why: $reasoning",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "Captured ${DateFormats.full(item.occurredAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Space.snug),
                    )
                }
            }

            Spacer(Modifier.height(Space.step))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                if (showingDismissed) {
                    PlainButton(onClick = onRestore, modifier = Modifier.weight(1f)) { Text("Put back") }
                } else {
                    Button(onClick = onAccept, modifier = Modifier.weight(1f)) { Text("Add") }
                    // Often the model is 90% right: the right task with a
                    // clumsy title or the wrong day. Fixing it here beats
                    // accepting and then editing, or dismissing and retyping.
                    com.taskmind.ui.design.PlainButton(onClick = { editing = true }, modifier = Modifier.weight(1f)) { Text("Edit") }
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
        }
    }

    if (editing) {
        EditAndAddSheet(
            item = item,
            onDismiss = { editing = false },
            onAdd = { edit ->
                editing = false
                onAcceptEdited(edit)
            },
        )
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
