@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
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
import com.taskmind.ui.tasks.CategoryDialog
import com.taskmind.ui.tasks.SaveSharedState
import com.taskmind.ui.tasks.SaveSharedViewModel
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
    /** v1.41: what TaskMind read that is not on the list, and why. */
    onOpenNotYet: () -> Unit = {},
    /** The Tasks tab, on a view ("AGENDA", "ALL", "WAITING"). */
    onOpenList: (String) -> Unit = {},
    onOpenPerson: (String) -> Unit = {},
    startWithEditor: Boolean = false,
    onEditorRequestHandled: () -> Unit = {},
    startWithDump: Boolean = false,
    dumpText: String = "",
    onDumpRequestHandled: () -> Unit = {},
    /** v1.47: the "Save to TaskMind" sheet for something shared in from another app. */
    saveShared: SaveSharedViewModel? = null,
    shareText: String? = null,
    shareImages: List<android.net.Uri> = emptyList(),
    onShareHandled: () -> Unit = {},
    /** A shared conversation is read as one, on the Import screen. */
    onReadAsConversation: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pulse by viewModel.pulse.collectAsStateWithLifecycle()
    val waiting by viewModel.waiting.collectAsStateWithLifecycle()
    val initials by viewModel.initials.collectAsStateWithLifecycle()
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val inbox by review.newTasks.collectAsStateWithLifecycle()
    val maybes by review.items.collectAsStateWithLifecycle()
    val reviewMessage by review.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // The same swipe gestures as the task list (v1.41), from the same setting.
    val uiPrefs = remember(context) { com.taskmind.prefs.UiPreferences(context) }
    val ui by uiPrefs.state.collectAsStateWithLifecycle(initialValue = com.taskmind.prefs.UiPreferences.State())

    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var showDump by remember { mutableStateOf(false) }
    var dumpStart by remember { mutableStateOf("") }
    // v1.47: a category for the selected tasks.
    var pickingCategory by remember { mutableStateOf(false) }
    val share by (saveShared?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow(SaveSharedState()) })
        .collectAsStateWithLifecycle()
    LaunchedEffect(shareText, shareImages) {
        val vm = saveShared ?: return@LaunchedEffect
        when {
            shareText != null -> vm.start(shareText)
            shareImages.isNotEmpty() -> vm.startImages(context, shareImages)
            else -> return@LaunchedEffect
        }
        onShareHandled()
    }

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
    // What "Read now" really did (v1.46.2): said once, in words, never assumed.
    val readNote by viewModel.readNote.collectAsStateWithLifecycle()
    LaunchedEffect(readNote) {
        val text = readNote ?: return@LaunchedEffect
        snackbar.showSnackbar(text, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
        viewModel.clearReadNote()
    }

    val mine = state.todayTasks + state.carriedTasks
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        // Long-press a task to select (v1.41): complete, delete, select all.
        topBar = {
            if (state.selectionMode) {
                com.taskmind.ui.tasks.SelectionBar(
                    count = state.selection.size,
                    onClear = viewModel::clearSelection,
                    onComplete = viewModel::bulkComplete,
                    onDelete = viewModel::bulkDelete,
                    onSelectAll = { viewModel.selectAll(mine.map { it.id }) }
                        .takeIf { mine.any { it.id !in state.selection } },
                    onCategory = { pickingCategory = true },
                )
            }
        },
        floatingActionButton = {
            if (!state.selectionMode) NewMenu(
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
                    Listening(onClick = onOpenNotYet)
                } else {
                    PulseCard(problem, onOpen = onOpenNotYet) {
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
                        onTitle = onOpenInbox,
                    )
                }
                item(key = "decide-card") {
                    val task = inbox.first()
                    // Keyed by task, so the next card starts at rest after a swipe.
                    androidx.compose.runtime.key(task.id) { DecideCard(
                        task = task,
                        behind = (inbox.size - 1).coerceAtMost(2),
                        onOpen = { onOpenTask(task.id) },
                        onAdd = { review.triage(task, TaskRepository.Triage.LATER) },
                        onOwner = { isMine -> review.setOwner(task, isMine) },
                        onDrop = { review.triage(task, TaskRepository.Triage.DROP) },
                        onOpenPerson = onOpenPerson,
                        swipeEnabled = !state.selectionMode,
                    ) }
                }
            }

            // ---- 1b. Maybes (v1.47): waiting for a yes, in full, decided here
            // with one tap. The same list is on the PM app's Today; a decision
            // on either is carried to the other.
            if (maybes.isNotEmpty()) {
                item(key = "maybes-head") {
                    SectionHeader(
                        title = "Waiting for your yes",
                        note = if (maybes.size == 1) "1 maybe" else "${maybes.size} maybes",
                        action = if (maybes.size > MAYBES_ON_TODAY) "See all" else null,
                        onAction = onOpenInbox,
                        onTitle = onOpenInbox,
                    )
                }
                items(maybes.take(MAYBES_ON_TODAY), key = { "maybe-" + it.id }) { item ->
                    MaybeCard(item, onAdd = { review.accept(item) }, onNo = { review.dismiss(item) })
                }
            }

            // ---- 2. Your day
            item(key = "day-head") {
                SectionHeader(
                    title = "Your day",
                    note = if (mine.isEmpty()) null else "${mine.size} left",
                    action = "Plan",
                    onAction = onPlanDay,
                    onTitle = { onOpenList("AGENDA") },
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
                // One row per item (v1.41), so each can be swiped and
                // long-pressed like on the task list.
                itemsIndexed(mine, key = { _, t -> "d-" + t.id }) { i, task ->
                    com.taskmind.ui.tasks.SwipeableTaskRow(
                        rightAction = ui.swipeRight,
                        leftAction = ui.swipeLeft,
                        enabled = !state.selectionMode,
                        onAction = { action -> viewModel.runSwipe(task, action) },
                        inset = PaddingValues(start = Space.edge, end = Space.edge, bottom = 2.dp),
                    ) {
                        DayRow(
                            task = task,
                            first = i == 0,
                            last = i == mine.lastIndex,
                            selected = task.id in state.selection,
                            selectionMode = state.selectionMode,
                            onOpen = { if (state.selectionMode) viewModel.toggleSelection(task.id) else onOpenTask(task.id) },
                            onLongClick = { viewModel.toggleSelection(task.id) },
                            onDone = { viewModel.complete(task) },
                            onOpenPerson = onOpenPerson,
                        )
                    }
                }
            }
            // Everything else on the list is one tap away, not out of sight.
            if (state.laterCount > 0) {
                item(key = "later") {
                    LinkLine(
                        text = if (state.laterCount == 1) "1 more task for later" else "${state.laterCount} more tasks for later",
                        onClick = { onOpenList("AGENDA") },
                    )
                }
            }
            if (state.suggestedTasks.isNotEmpty()) {
                item(key = "suggest-head") {
                    SectionHeader(
                        title = "Suggested",
                        note = "${state.suggestedTasks.size}",
                        action = "Add all",
                        onAction = { viewModel.planToday(state.suggestedTasks.map { it.id }) },
                        onTitle = { onOpenList("AGENDA") },
                    )
                }
                // v1.42: one row each, so suggestions swipe like your day.
                val shown = state.suggestedTasks.take(5)
                itemsIndexed(shown, key = { _, t -> "s-" + t.id }) { i, task ->
                    com.taskmind.ui.tasks.SwipeableTaskRow(
                        rightAction = ui.swipeRight,
                        leftAction = ui.swipeLeft,
                        enabled = !state.selectionMode,
                        onAction = { action -> viewModel.runSwipe(task, action) },
                        inset = PaddingValues(start = Space.edge, end = Space.edge, bottom = 2.dp),
                    ) {
                        SuggestRow(
                            task = task,
                            first = i == 0,
                            last = i == shown.lastIndex,
                            reason = state.reasons[task.id],
                            onOpen = { onOpenTask(task.id) },
                            onAdd = { viewModel.planToday(listOf(task.id)) },
                        )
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
                        onTitle = onOpenWaiting,
                    )
                }
                items(waiting.take(3), key = { "w-" + it.id }) { task ->
                    // v1.42: swipe here too - right when they have done it.
                    com.taskmind.ui.tasks.SwipeableTaskRow(
                        rightAction = ui.swipeRight,
                        leftAction = ui.swipeLeft,
                        enabled = !state.selectionMode,
                        onAction = { action -> viewModel.runSwipe(task, action) },
                        inset = PaddingValues(horizontal = Space.edge, vertical = Space.tight),
                        corner = Radius.card,
                    ) {
                        WaitingCard(task = task, onOpen = { onOpenTask(task.id) }, onNudge = { onNudge(task.id) }, onOpenPerson = onOpenPerson)
                    }
                }
            }

            // ---- 4. Nothing missed (v1.41)
            item(key = "not-yet") {
                LinkCard(
                    title = "Not yet tasks",
                    body = "Messages TaskMind read that are not on your list - skipped, set aside or still waiting - with one tap to recover each.",
                    onClick = onOpenNotYet,
                )
            }
        }
    }

    if (showEditor) {
        TaskEditorSheet(
            onDismiss = { showEditor = false },
            onSave = { title, notes, dueAt, priority, tags, reminderAt, rule, area ->
                viewModel.createTask(title, notes, dueAt, priority, null, tags, reminderAt, rule, area = area)
                showEditor = false
            },
            areas = state.areas,
            onNewArea = { viewModel.addArea(it) },
        )
    }
    if (share.open && saveShared != null) {
        androidx.compose.runtime.key(share.session) {
        TaskEditorSheet(
            heading = "Save to TaskMind",
            prefill = share.prefill,
            status = share.status,
            reading = share.reading,
            areas = state.areas,
            onNewArea = { viewModel.addArea(it) },
            onDismiss = { saveShared.close() },
            onSave = { title, notes, dueAt, priority, tags, reminderAt, rule, area ->
                // A saved share is a thing to do sometime, not today's plan.
                viewModel.createTask(
                    title, notes, dueAt, priority, null, tags, reminderAt, rule,
                    area = area,
                    planToday = false,
                    onResult = { id ->
                        scope.launch {
                            snackbar.showSnackbar(
                                if (id == null) "Could not save that" else if (area != null) "Saved to $area" else "Saved to your tasks",
                            )
                        }
                    },
                )
                saveShared.close()
            },
            footer = {
                if (share.text.isNotBlank()) {
                    val conversation = com.taskmind.core.SharedItem.isConversation(share.text)
                    TextButton(
                        onClick = {
                            val text = share.text
                            saveShared.close()
                            if (conversation) {
                                onReadAsConversation(text)
                            } else {
                                dumpStart = text
                                showDump = true
                            }
                        },
                    ) {
                        Text(if (conversation) "Read it as a conversation instead" else "Find several tasks in it instead")
                    }
                }
            },
        )
        }
    }
    if (pickingCategory) {
        CategoryDialog(
            count = state.selection.size,
            areas = state.areas,
            onPick = { area ->
                viewModel.bulkSetArea(area)
                pickingCategory = false
            },
            onDismiss = { pickingCategory = false },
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
private fun Listening(onClick: () -> Unit) {
    // v1.41: tappable - it opens what was read and is not on the list.
    Row(
        Modifier
            .padding(start = Space.edge, top = Space.snug)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClickLabel = "See what is not yet a task", onClick = onClick)
            .heightIn(min = 36.dp)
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
        Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Capture has stopped: what, and the one button that fixes it. The whole
 * card opens "Not yet tasks" (v1.41), which lists the messages affected.
 */
@Composable
private fun PulseCard(problem: CapturePulse.Problem, onOpen: () -> Unit, onAction: () -> Unit) {
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(problem.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "See the messages",
                )
            }
            Text(problem.body, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(problem.actionLabel) }
                TextButton(
                    onClick = onOpen,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) { Text("See the messages") }
            }
        }
    }
}

/** One quiet line that opens a list. */
@Composable
private fun LinkLine(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(horizontal = Space.snug, vertical = Space.tight)) {
        Text(text)
        Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** A card that opens a screen: a title, a line, a chevron. */
@Composable
private fun LinkCard(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.section),
    ) {
        Row(Modifier.padding(horizontal = Space.edge, vertical = Space.step), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
            )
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
    onOpenPerson: (String) -> Unit = {},
    /** v1.42: swipe right to keep it, left for "Not a task". */
    swipeEnabled: Boolean = true,
) {
    val theirs = WaitingOn.matches(task.title, task.tags)
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    // Only a one-to-one source has a person page to open.
    val person = who?.takeIf { !it.contains(" in ") }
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
        // v1.42: swipe the card right to keep it, left when it is not a task.
        com.taskmind.ui.tasks.SwipeRow(
            right = com.taskmind.ui.tasks.Swipe(
                label = if (theirs) "Keep" else "Add to list",
                icon = Icons.Filled.Check,
                tone = com.taskmind.ui.tasks.Swipe.Tone.POSITIVE,
                act = onAdd,
            ),
            left = com.taskmind.ui.tasks.Swipe(
                label = "Not a task",
                icon = Icons.Outlined.Delete,
                tone = com.taskmind.ui.tasks.Swipe.Tone.DESTRUCTIVE,
                act = onDrop,
            ),
            enabled = swipeEnabled,
            inset = PaddingValues(bottom = if (behind > 0) 14.dp else 0.dp),
            corner = Radius.card,
        ) {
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.chip))
                        .clickable(enabled = person != null, onClickLabel = "Open $who") { person?.let(onOpenPerson) },
                ) {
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
                            modifier = Modifier.clickable(onClickLabel = "Change the date", onClick = onOpen),
                        )
                    }
                    if (theirs) {
                        Pill(
                            "They do it",
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.clickable(onClickLabel = "It is mine") { onOwner(true) },
                        )
                    }
                    if (Ownership.isUnclear(task.notes)) {
                        Pill(
                            "Not sure who does it",
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.clickable(onClickLabel = "Open it", onClick = onOpen),
                        )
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

/**
 * One of today's tasks (v1.41): its own white row, joined to its neighbours,
 * so it can be swiped, long-pressed to select, and ticked off.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun DayRow(
    task: TaskEntity,
    first: Boolean,
    last: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onDone: () -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    val late = task.dueAt?.let { DateFormats.isOverdue(it) } == true
    val outer = Radius.card
    val inner = 6.dp
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
    val person = AlertCopy.from(task.sourceType, task.sourceLabel)?.takeIf { !it.contains(" in ") }
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge)
            .padding(bottom = 2.dp)
            .clip(shape)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick, onLongClickLabel = "Select"),
    ) {
        Row(
            Modifier
                .heightIn(min = 64.dp)
                .padding(start = Space.tight, end = Space.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !selectionMode, onClickLabel = "Mark done", role = Role.Checkbox, onClick = onDone),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(24.dp)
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
            if (person != null && !selectionMode) {
                // Their badge opens their page: what else is open with them.
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = "Open $person") { onOpenPerson(person) },
                    contentAlignment = Alignment.Center,
                ) {
                    PersonBadge(person, size = 28.dp)
                }
            }
        }
    }
}

@Composable
private fun SuggestRow(
    task: TaskEntity,
    first: Boolean,
    last: Boolean,
    reason: String?,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
) {
    // v1.42: joined rows, one per item, the way "Your day" is drawn.
    val outer = Radius.card
    val inner = 6.dp
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge)
            .padding(bottom = 2.dp)
            .clip(shape)
            .clickable(onClick = onOpen),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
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
}

/** A promise owed to the user, in amber, with the nudge one tap away. */
@Composable
private fun WaitingCard(task: TaskEntity, onOpen: () -> Unit, onNudge: () -> Unit, onOpenPerson: (String) -> Unit = {}) {
    val who = AlertCopy.from(task.sourceType, task.sourceLabel)
    val person = who?.takeIf { !it.contains(" in ") }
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
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(enabled = person != null, onClickLabel = "Open $who") { person?.let(onOpenPerson) },
                    contentAlignment = Alignment.Center,
                ) {
                    PersonBadge(who, size = 36.dp)
                }
                Spacer(Modifier.width(Space.snug))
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

private const val MAYBES_ON_TODAY = 3

/**
 * One maybe on Today: the whole title and the words it came from, never cut,
 * with Add and No. Read in seconds, decided in one tap.
 */
@Composable
private fun MaybeCard(item: com.taskmind.data.db.entity.ReviewItemEntity, onAdd: () -> Unit, onNo: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.tight),
    ) {
        Column(Modifier.padding(Space.edge), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            item.sourceLabel?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelMedium)
            }
            item.evidence?.takeIf { it.isNotBlank() }?.let {
                Text("\u201C$it\u201D", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onAdd) { Text("Add") }
                TextButton(onClick = onNo) { Text("Not a task") }
            }
        }
    }
}
