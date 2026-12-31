@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.taskmind.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.CapturePulse
import com.taskmind.core.MyTasks
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.prefs.UiPreferences
import com.taskmind.ui.braindump.BrainDumpSheet
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.SectionHeader
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import com.taskmind.ui.review.ReviewViewModel
import com.taskmind.ui.tasks.CategoryDialog
import com.taskmind.ui.tasks.SaveSharedState
import com.taskmind.ui.tasks.SaveSharedViewModel
import com.taskmind.ui.tasks.TaskEditorSheet
import com.taskmind.ui.tasks.TaskListViewModel
import kotlinx.coroutines.launch

/** The three views of the Tasks tab. */
private enum class Segment(val label: String) { TODAY("Today"), UPCOMING("Upcoming"), DONE("Done") }

/**
 * The Tasks tab (v1.55): the tasks you have said yes to, and nothing else.
 *
 * Today (what is late, then today), Upcoming, and Done. What still needs your
 * yes is on Confirm, and what others owe you is on Waiting, so each task is in
 * one place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyTasksScreen(
    viewModel: TaskListViewModel,
    review: ReviewViewModel,
    onOpenTask: (String) -> Unit,
    onOpenNameSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStatus: () -> Unit,
    onPlanDay: () -> Unit,
    /** What was read and is not a task: opened from the red capture card. */
    onOpenSkipped: () -> Unit,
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
    val home by viewModel.home.collectAsStateWithLifecycle()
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

    var segment by rememberSaveable { mutableStateOf(Segment.TODAY) }

    val today = home.sections.filter { it.first.today }.flatMap { it.second }
    val upcoming = home.sections.filter { !it.first.today }.flatMap { it.second }
    val shown = when (segment) {
        Segment.TODAY -> today
        Segment.UPCOMING -> upcoming
        Segment.DONE -> emptyList()
    }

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
                    onSelectAll = { viewModel.selectAll(shown.map { it.id }) }
                        .takeIf { shown.any { it.id !in state.selection } },
                    onToday = {
                        viewModel.planToday(state.selection.toList())
                        viewModel.clearSelection()
                    },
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
                Row(
                    Modifier.fillMaxWidth().padding(start = Space.edge + Space.tight, end = Space.snug, top = Space.edge),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("My tasks", style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
                    ReadMyDayButton(
                        lines = {
                            com.taskmind.core.DayReading.lines(
                                day = today.map { com.taskmind.core.DayReading.Item(it.title, it.dueAt) },
                                waiting = waiting.size,
                                toDecide = inbox.size + maybes.size,
                                now = System.currentTimeMillis(),
                            )
                        },
                        onMessage = { text ->
                            scope.launch {
                                snackbar.showSnackbar(text, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
                            }
                        },
                    )
                }
            }

            // Said only when something is wrong: capture has stopped.
            pulse?.let { problem ->
                item(key = "pulse") {
                    PulseCard(problem, onOpen = onOpenSkipped) {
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

            item(key = "segments") {
                SegmentRow(segment) {
                    viewModel.clearSelection()
                    segment = it
                }
            }

            fun rows(key: String, tasks: List<TaskEntity>, done: Boolean = false) {
                taskRows(key, tasks, done, ui, state.selection, state.selectionMode, viewModel, onOpenTask, onOpenPerson)
            }

            when (segment) {
                Segment.TODAY, Segment.UPCOMING -> {
                    val sections = home.sections.filter { it.first.today == (segment == Segment.TODAY) }
                    sections.forEach { (section, tasks) ->
                        item(key = "head-" + section.name) {
                            SectionHeader(
                                title = section.label,
                                note = "${tasks.size}",
                                action = if (section == MyTasks.Section.TODAY) "Plan" else null,
                                onAction = onPlanDay,
                            )
                        }
                        rows(section.name, tasks)
                    }
                    if (sections.isEmpty() && home.loaded) {
                        item(key = "empty") {
                            Empty(
                                if (segment == Segment.TODAY) {
                                    "Nothing for today. Tasks without a date are under Upcoming."
                                } else {
                                    "Nothing coming up."
                                },
                            )
                        }
                        if (segment == Segment.TODAY) {
                            item(key = "plan") {
                                TextButton(onClick = onPlanDay, modifier = Modifier.padding(horizontal = Space.snug)) { Text("Plan my day") }
                            }
                        }
                    }
                }
                Segment.DONE -> {
                    if (home.done.isEmpty() && home.loaded) {
                        item(key = "empty") { Empty("Tasks you tick off appear here, newest first.") }
                    } else {
                        item(key = "done-head") { SectionHeader(title = "Done", note = "${home.done.size}") }
                        rows("done", home.done, done = true)
                    }
                }
            }
        }
    }

    if (showEditor) {
        TaskEditorSheet(
            onDismiss = { showEditor = false },
            onSave = { title, notes, dueAt, priority, tags, reminderAt, rule, area ->
                // Added while looking at Today: it is for today, unless dated later.
                val forToday = segment == Segment.TODAY &&
                    (dueAt == null || dueAt <= com.taskmind.core.DateResolver.endOfDay(System.currentTimeMillis()))
                viewModel.createTask(title, notes, dueAt, priority, null, tags, reminderAt, rule, area = area, planToday = forToday)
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

/** One row per task, so each can be swiped, long-pressed and ticked off. */
private fun LazyListScope.taskRows(
    key: String,
    tasks: List<TaskEntity>,
    done: Boolean,
    ui: UiPreferences.State,
    selection: Set<String>,
    selectionMode: Boolean,
    viewModel: TaskListViewModel,
    onOpenTask: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
) {
    itemsIndexed(tasks, key = { _, t -> "$key-" + t.id }) { i, task ->
        com.taskmind.ui.tasks.SwipeableTaskRow(
            rightAction = ui.swipeRight,
            leftAction = ui.swipeLeft,
            enabled = !selectionMode,
            onAction = { action -> viewModel.runSwipe(task, action) },
            inset = PaddingValues(start = Space.edge, end = Space.edge, bottom = 2.dp),
        ) {
            DayRow(
                task = task,
                first = i == 0,
                last = i == tasks.lastIndex,
                selected = task.id in selection,
                selectionMode = selectionMode,
                onOpen = { if (selectionMode) viewModel.toggleSelection(task.id) else onOpenTask(task.id) },
                onLongClick = { viewModel.toggleSelection(task.id) },
                onDone = { if (done) viewModel.reopen(task) else viewModel.complete(task) },
                onOpenPerson = onOpenPerson,
                done = done,
            )
        }
    }
}

@Composable
private fun SegmentRow(selected: Segment, onSelect: (Segment) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(Space.hair),
        horizontalArrangement = Arrangement.spacedBy(Space.hair),
    ) {
        Segment.entries.forEach { segment ->
            val on = segment == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(if (on) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .selectable(selected = on, role = Role.Tab) { onSelect(segment) }
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    segment.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = Space.step),
    )
}
