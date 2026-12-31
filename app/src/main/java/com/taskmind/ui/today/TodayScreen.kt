@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.taskmind.ui.today

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.CapturePulse
import com.taskmind.data.repo.TaskRepository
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
import com.taskmind.ui.tasks.TaskView
import kotlinx.coroutines.launch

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

            // ---- 1. To decide (v1.48: one list). The newest captured task,
            // then the ones TaskMind was not sure of, in full, each settled
            // with one tap. The same list, with the same count, is on the PM
            // app's Today; a decision on either is carried to the other.
            val toDecide = inbox.size + maybes.size
            if (toDecide > 0) {
                item(key = "decide-head") {
                    SectionHeader(
                        title = "To decide",
                        note = "$toDecide",
                        action = if (toDecide > 1) "See all" else null,
                        onAction = onOpenInbox,
                        onTitle = onOpenInbox,
                    )
                }
            }
            if (inbox.isNotEmpty()) {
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

            items(maybes.take(if (inbox.isEmpty()) MAYBES_ON_TODAY else 1), key = { "maybe-" + it.id }) { item ->
                MaybeCard(item, onAdd = { review.accept(item) }, onNo = { review.dismiss(item) })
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
            item(key = "read-day") {
                ReadMyDayButton(
                    lines = {
                        com.taskmind.core.DayReading.lines(
                            day = mine.map { com.taskmind.core.DayReading.Item(it.title, it.dueAt) },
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
