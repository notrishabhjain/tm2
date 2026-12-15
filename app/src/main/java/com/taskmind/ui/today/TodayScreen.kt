@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.CapturePulse
import com.taskmind.core.DateResolver
import com.taskmind.core.Ownership
import com.taskmind.core.WaitingOn
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.data.repo.TaskRepository
import com.taskmind.intake.AlertCopy
import com.taskmind.ui.braindump.BrainDumpSheet
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.PersonBadge
import com.taskmind.ui.design.Pill
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.SectionHeader
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.captureLine
import com.taskmind.ui.design.taskMeta
import com.taskmind.ui.review.ReviewViewModel
import com.taskmind.ui.tasks.TaskEditorSheet
import com.taskmind.ui.tasks.TaskListViewModel
import com.taskmind.ui.tasks.TaskView
import com.taskmind.ui.tasks.VoiceNoteButton
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Today (v1.39): the one screen the day starts from.
 *
 * Three questions, in the order they matter:
 *  1. What is new and needs a decision? The newest captured task, on top of
 *     a stack, settled with one tap: on the list, theirs, or not a task.
 *  2. What am I doing today? Today's list and what is left from before.
 *  3. Who owes me? The promises to chase, with a nudge one tap away.
 *
 * Everything else - every task, every filter - is on the Tasks tab.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(
    viewModel: TaskListViewModel,
    review: ReviewViewModel,
    onOpenTask: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNameSettings: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenStatus: () -> Unit,
    onOpenWaiting: () -> Unit,
    onPlanDay: () -> Unit,
    onNudge: (String) -> Unit,
    startWithEditor: Boolean = false,
    onEditorRequestHandled: () -> Unit = {},
    startWithDump: Boolean = false,
    dumpText: String = "",
    onDumpRequestHandled: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pulse by viewModel.pulse.collectAsStateWithLifecycle()
    val waiting by viewModel.waiting.collectAsStateWithLifecycle()
    val initials by viewModel.initials.collectAsStateWithLifecycle()
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val inbox by review.newTasks.collectAsStateWithLifecycle()
    val reviewMessage by review.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var showDump by remember { mutableStateOf(false) }
    var dumpStart by remember { mutableStateOf("") }

    // Today always shows the day, whatever the list was left on.
    LaunchedEffect(Unit) { if (state.view != TaskView.FOCUS) viewModel.setView(TaskView.FOCUS) }
    LaunchedEffect(startWithEditor) {
        if (startWithEditor) {
            showEditor = true
            onEditorRequestHandled()
        }
    }
    LaunchedEffect(startWithDump) {
        if (startWithDump) {
            dumpStart = dumpText
            showDump = true
            onDumpRequestHandled()
        }
    }
    LaunchedEffect(undo) {
        val action = undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(action.message, actionLabel = "Undo", withDismissAction = true)
        if (result == SnackbarResult.ActionPerformed) viewModel.runUndo(action) else viewModel.consumeUndo()
    }
    LaunchedEffect(reviewMessage) {
        val text = reviewMessage ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        review.clearMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            NewMenu(
                open = menuOpen,
                onToggle = { menuOpen = !menuOpen },
                onType = {
                    menuOpen = false
                    showEditor = true
                },
                onDump = {
                    menuOpen = false
                    dumpStart = ""
                    showDump = true
                },
                onMessage = { text -> scope.launch { snackbar.showSnackbar(text) } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 140.dp),
        ) {
            item(key = "head") {
                Header(initials = initials, onOpenSettings = onOpenSettings)
            }

            item(key = "pulse") {
                val problem = pulse
                if (problem == null) {
                    Listening()
                } else {
                    PulseCard(problem) {
                        when (problem.action) {
                            CapturePulse.Action.FIX_NOTIFICATION_ACCESS -> runCatching {
                                context.startActivity(
                                    com.taskmind.capture.NotificationCaptureService.settingsIntent()
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            CapturePulse.Action.RETRY_NOW -> viewModel.retryCaptureNow()
                            CapturePulse.Action.OPEN_HEALTH -> onOpenStatus()
                            CapturePulse.Action.OPEN_PRIVACY,
                            CapturePulse.Action.OPEN_PROVIDERS -> onOpenSettings()
                        }
                    }
                }
            }

            // The one setting that changes what gets captured, asked for
            // where it will be seen.
            if (!state.ownNamesSet || !state.aboutMeSet) {
                item(key = "name") {
                    Nudge(
                        title = if (!state.ownNamesSet) "Tell TaskMind your name" else "Tell TaskMind about your work",
                        body = if (!state.ownNamesSet) {
                            "So it can tell what is asked of you from what is asked of others, in groups and on calls."
                        } else {
                            "Ten lines on your role and key people - the biggest single improvement to what becomes a task."
                        },
                        onClick = onOpenNameSettings,
                    )
                }
            }

            // ---- 1. To decide
            if (inbox.isNotEmpty()) {
                item(key = "decide-head") {
                    SectionHeader(
                        title = "To decide",
                        note = if (inbox.size == 1) "1 new" else "${inbox.size} new",
                        action = if (inbox.size > 1) "See all" else null,
                        onAction = onOpenInbox,
                    )
                }
                item(key = "decide-card") {
                    val task = inbox.first()
                    DecideCard(
                        task = task,
                        behind = (inbox.size - 1).coerceAtMost(2),
                        onOpen = { onOpenTask(task.id) },
                        onAdd = { review.triage(task, TaskRepository.Triage.LATER) },
                        onOwner = { mine -> review.setOwner(task, mine) },
                        onDrop = { review.triage(task, TaskRepository.Triage.DROP) },
                    )
                }
            } else if (state.pendingReviewCount > 0) {
                item(key = "maybes") {
                    TextButton(onClick = onOpenInbox, modifier = Modifier.padding(horizontal = Space.snug, vertical = Space.tight)) {
                        Text(
                            if (state.pendingReviewCount == 1) "1 maybe to look at" else "${state.pendingReviewCount} maybes to look at",
                        )
                    }
                }
            }

            // ---- 2. Your day
            val mine = state.todayTasks + state.carriedTasks
            item(key = "day-head") {
                SectionHeader(
                    title = "Your day",
                    note = if (mine.isEmpty()) null else "${mine.size} left",
                    action = "Plan",
                    onAction = onPlanDay,
                )
            }
            if (mine.isEmpty()) {
                item(key = "day-empty") {
                    Text(
                        "Nothing planned yet. Add from the suggestions below, or let the Twin pick and time your day.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.edge + Space.tight),
                    )
                }
            } else {
                item(key = "day-list") {
                    Grouped {
                        mine.forEachIndexed { i, task ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
                            DayRow(
                                task = task,
                                onOpen = { onOpenTask(task.id) },
                                onDone = { viewModel.complete(task) },
                            )
                        }
                    }
                }
            }
            if (state.suggestedTasks.isNotEmpty()) {
                item(key = "suggest-head") {
                    SectionHeader(
                        title = "Suggested",
                        note = "${state.suggestedTasks.size}",
                        action = "Add all",
                        onAction = { viewModel.planToday(state.suggestedTasks.map { it.id }) },
                    )
                }
                item(key = "suggest-list") {
                    Grouped {
                        state.suggestedTasks.take(5).forEachIndexed { i, task ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
                            SuggestRow(
                                task = task,
                                reason = state.reasons[task.id],
                                onOpen = { onOpenTask(task.id) },
                                onAdd = { viewModel.planToday(listOf(task.id)) },
                            )
                        }
                    }
                }
            }

            // ---- 3. Waiting on
            if (waiting.isNotEmpty()) {
                item(key = "wait-head") {
                    SectionHeader(
                        title = "Waiting on",
                        note = "${waiting.size}",
                        action = if (waiting.size > 3) "See all" else null,
                        onAction = onOpenWaiting,
                    )
                }
                items(waiting.take(3), key = { "w-" + it.id }) { task ->
                    WaitingCard(task = task, onOpen = { onOpenTask(task.id) }, onNudge = { onNudge(task.id) })
                }
            }
        }
    }

    if (showEditor) {
        TaskEditorSheet(
            onDismiss = { showEditor = false },
            onSave = { title, notes, dueAt, priority, tags, reminderAt, rule ->
                viewModel.createTask(title, notes, dueAt, priority, null, tags, reminderAt, rule)
                showEditor = false
            },
        )
    }
    if (showDump) {
        BrainDumpSheet(
            initialText = dumpStart,
            onDismiss = {
                showDump = false
                dumpStart = ""
            },
            onAdded = { n ->
                showDump = false
                scope.launch { snackbar.showSnackbar(if (n == 1) "Added 1 task" else "Added $n tasks") }
            },
        )
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

@Composable
private fun Header(initials: String, onOpenSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                Instant.ofEpochMilli(System.currentTimeMillis()).atZone(DateResolver.IST).format(dayFormat),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Today", style = MaterialTheme.typography.displaySmall)
        }
        Surface(
            onClick = onOpenSettings,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (initials.isBlank()) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                } else {
                    Text(initials, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Capture is working: said quietly, in one green line. */
@Composable
private fun Listening() {
    Row(
        Modifier
            .padding(start = Space.edge, top = Space.snug)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = Space.step, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(Space.snug))
        Text(
            "Listening to your chats, calls and email",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** Capture has stopped: what, and the one button that fixes it. */
@Composable
private fun PulseCard(problem: CapturePulse.Problem, onAction: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text(problem.title, style = MaterialTheme.typography.titleMedium)
            Text(problem.body, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(problem.actionLabel) }
        }
    }
}

@Composable
private fun Nudge(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * The newest captured task, on top of the ones behind it. Who said it and
 * where, their words, and the three answers: on the list, theirs, not a task.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecideCard(
    task: TaskEntity,
    behind: Int,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onOwner: (mine: Boolean) -> Unit,
    onDrop: () -> Unit,
) {
    val theirs = WaitingOn.matches(task.title, task.tags)
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge),
    ) {
        // The cards waiting behind this one, peeking out underneath.
        if (behind >= 2) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = Space.section)
                    .height(32.dp)
                    .clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
        if (behind >= 1) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = (-7).dp)
                    .fillMaxWidth()
                    .padding(horizontal = Space.step)
                    .height(32.dp)
                    .clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
        Surface(
            onClick = onOpen,
            shape = RoundedCornerShape(Radius.card),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (behind > 0) 14.dp else 0.dp),
        ) {
            Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.snug + 2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (who != null) {
                        PersonBadge(who, size = 28.dp)
                        Spacer(Modifier.width(Space.snug))
                        Text(who, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(
                            " · " + captureLine(task),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    } else {
                        Text(captureLine(task), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(task.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                task.evidence?.takeIf { it.isNotBlank() }?.let { words ->
                    Text(
                        "“${words.take(200)}”",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    task.dueAt?.let {
                        val late = DateFormats.isOverdue(it)
                        Pill(
                            "Due " + DateFormats.due(it).replaceFirstChar { c -> c.lowercase() },
                            container = if (late) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                            content = if (late) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (theirs) {
                        Pill("They do it", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                    if (Ownership.isUnclear(task.notes)) {
                        Pill("Not sure who does it", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onAdd, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(if (theirs) "Keep" else "Add to list", maxLines = 1)
                    }
                    FilledTonalButton(onClick = { onOwner(theirs) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(if (theirs) "Mine" else "Theirs", maxLines = 1)
                    }
                    TextButton(onClick = onDrop, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not a task", maxLines = 1) }
                }
            }
        }
    }
}

/** A white rounded group of rows, the way the day's list is drawn. */
@Composable
private fun Grouped(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge),
    ) {
        Column { content() }
    }
}

@Composable
private fun DayRow(task: TaskEntity, onOpen: () -> Unit, onDone: () -> Unit) {
    val late = task.dueAt?.let { DateFormats.isOverdue(it) } == true
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .heightIn(min = 60.dp)
            .padding(start = Space.tight, end = Space.edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = "Mark done", role = Role.Checkbox, onClick = onDone),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(22.dp)
                    .border(2.dp, if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, CircleShape),
            )
        }
        Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = taskMeta(task)
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SuggestRow(task: TaskEntity, reason: String?, onOpen: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .heightIn(min = 60.dp)
            .padding(start = Space.edge, end = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = reason ?: taskMeta(task)
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FilledTonalButton(onClick = onAdd) { Text("Today") }
    }
}

/** A promise owed to the user, in amber, with the nudge one tap away. */
@Composable
private fun WaitingCard(task: TaskEntity, onOpen: () -> Unit, onNudge: () -> Unit) {
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Row(
            Modifier.padding(start = Space.step, end = Space.snug, top = Space.snug, bottom = Space.snug),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (who != null) {
                PersonBadge(who, size = 36.dp)
                Spacer(Modifier.width(Space.step))
            }
            Column(Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    taskMeta(task).ifBlank { "Promised to you" },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.snug))
            Button(
                onClick = onNudge,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) { Text("Nudge") }
        }
    }
}

/**
 * One "New" button that opens into the three ways to add: type it, say it
 * (hold to record), or empty your head into a brain dump.
 */
@Composable
private fun NewMenu(
    open: Boolean,
    onToggle: () -> Unit,
    onType: () -> Unit,
    onDump: () -> Unit,
    onMessage: (String) -> Unit,
) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Space.step)) {
        if (open) {
            MenuItem("Hold to speak") { VoiceNoteButton(onMessage = onMessage) }
            MenuItem("Brain dump") {
                SmallFloatingActionButton(onClick = onDump) { Icon(Icons.Outlined.EditNote, contentDescription = "Brain dump") }
            }
            MenuItem("Type a task") {
                SmallFloatingActionButton(onClick = onType) { Icon(Icons.Outlined.Edit, contentDescription = "Type a task") }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onToggle,
            icon = { Icon(if (open) Icons.Filled.Close else Icons.Filled.Add, contentDescription = null) },
            text = { Text(if (open) "Close" else "New", fontWeight = FontWeight.Bold) },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun MenuItem(label: String, button: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.step)) {
        Surface(
            shape = RoundedCornerShape(Radius.pill),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 2.dp,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = Space.step, vertical = Space.snug))
        }
        button()
    }
}
