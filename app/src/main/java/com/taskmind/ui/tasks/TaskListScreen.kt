package com.taskmind.ui.tasks

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.prefs.UiPreferences
import com.taskmind.ui.braindump.BrainDumpSheet
import com.taskmind.ui.design.Empty
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import com.taskmind.ui.design.listContentPadding
import kotlinx.coroutines.launch

/**
 * The screen the app is for.
 *
 * Rebuilt around one idea: the answer to "what do I have to do" should be
 * legible without reading. That means the agenda's own headings carry the
 * counts, overdue work is coloured rather than merely listed, and everything
 * that is not a task title is quieter than the task title.
 *
 * The view model is untouched - this is presentation only, over exactly the
 * same state and the same calls.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TaskListScreen(
    viewModel: TaskListViewModel,
    onBack: () -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenCalls: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenNameSettings: () -> Unit = onOpenSettings,
    /** Opened from the widget's "+": open the new-task sheet. */
    startWithEditor: Boolean = false,
    onEditorRequestHandled: () -> Unit = {},
    /** Ask the task list a question in words (Ask TaskMind). */
    onAsk: (String) -> Unit = {},
    /** Opened from the "Brain dump" shortcut: open the brain-dump sheet. */
    startWithDump: Boolean = false,
    /** What the brain dump opens with, e.g. which meeting it is about. */
    dumpText: String = "",
    onDumpRequestHandled: () -> Unit = {},
    /** Hand today to the twin: it picks, times and proposes, the user applies. */
    onPlanDay: () -> Unit = {},
    /** A person's page: tasks between you and your chat with them. */
    onOpenPerson: (String) -> Unit = {},
    /** The views this screen offers: Today and People have screens of their own. */
    views: List<TaskView> = TaskView.entries,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Opened to find something: on every task, with the search box ready.
    LaunchedEffect(Unit) {
        if (state.view !in views) {
            viewModel.setView(views.first())
            viewModel.setSearching(true)
        }
    }
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val pulse by viewModel.pulse.collectAsStateWithLifecycle()
    val pulseContext = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    val uiPrefs = remember(context) { UiPreferences(context) }
    val ui by uiPrefs.state.collectAsStateWithLifecycle(initialValue = UiPreferences.State())
    var showEditor by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startWithEditor) {
        if (startWithEditor) {
            showEditor = true
            onEditorRequestHandled()
        }
    }
    var showFilters by remember { mutableStateOf(false) }
    // v1.47: file the selected tasks under a category.
    var pickingCategory by remember { mutableStateOf(false) }
    var showDump by remember { mutableStateOf(false) }
    var dumpStart by remember { mutableStateOf("") }
    LaunchedEffect(startWithDump) {
        if (startWithDump) {
            dumpStart = dumpText
            showDump = true
            onDumpRequestHandled()
        }
    }
    var showCleanup by remember { mutableStateOf(false) }
    val cleanup by viewModel.cleanup.collectAsStateWithLifecycle()

    // What "Read now" really did (v1.46.2): said once, in words, never assumed.
    val readNote by viewModel.readNote.collectAsStateWithLifecycle()
    LaunchedEffect(readNote) {
        val text = readNote ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
        viewModel.clearReadNote()
    }

    // Spec 16: undo for every destructive action, via snackbar.
    LaunchedEffect(undo) {
        val action = undo ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = action.message,
            actionLabel = "Undo",
            withDismissAction = true,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.runUndo(action) else viewModel.consumeUndo()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (state.selectionMode) {
                SelectionBar(
                    count = state.selection.size,
                    onClear = viewModel::clearSelection,
                    onComplete = viewModel::bulkComplete,
                    onDelete = viewModel::bulkDelete,
                    onSelectAll = { viewModel.selectAll(state.tasks.map { it.id }) }
                        .takeIf { state.tasks.any { it.id !in state.selection } },
                    onToday = {
                        viewModel.planToday(state.selection.toList())
                        viewModel.clearSelection()
                    },
                    onCategory = { pickingCategory = true },
                )
            } else {
                TopAppBar(
                    title = { Text("All tasks", style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    actions = {
                        // One tap: read anything waiting in the capture queue and
                        // sync both ways with the web mirror and the PM app.
                        IconButton(onClick = {
                            scope.launch {
                                val outcome = com.taskmind.di.AppContainer.get(context).syncLane.syncAndExplain()
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(outcome.message)
                            }
                        }) {
                            Icon(Icons.Outlined.Sync, contentDescription = "Sync now")
                        }
                        IconButton(onClick = { dumpStart = ""; showDump = true }) {
                            Icon(Icons.Outlined.EditNote, contentDescription = "Brain dump")
                        }
                        IconButton(onClick = { viewModel.setSearching(!state.searching) }) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search tasks")
                        }
                        // Sort, group, work/personal and tags all live in one
                        // sheet behind this button. They used to be three rows
                        // of chips stacked above the first task.
                        IconButton(onClick = { showFilters = true }) {
                            BadgedBox(
                                badge = { if (state.profile != null || state.tag != null) Badge() },
                            ) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Filter, sort and group")
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!state.selectionMode) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    VoiceNoteButton { message ->
                        scope.launch { snackbarHostState.showSnackbar(message) }
                    }
                    Spacer(Modifier.height(Space.step))
                    FloatingActionButton(onClick = { showEditor = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "New task")
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (state.searching) {
                SearchField(
                    query = state.query,
                    onQuery = viewModel::setQuery,
                    onClose = {
                        viewModel.setQuery("")
                        viewModel.setSearching(false)
                    },
                )
                // Search matches words; a question needs reading. Once the
                // query looks like a question, offer to ask it instead.
                if (looksLikeQuestion(state.query)) {
                    TextButton(
                        onClick = { onAsk(state.query.trim()) },
                        modifier = Modifier.padding(horizontal = Space.step),
                    ) { Text("Ask TaskMind: \u201c${state.query.trim().take(40)}\u201d") }
                }
            }

            // The one setting that changes what gets captured. Without a name
            // the group filter cannot tell a request to you from one between
            // two colleagues, so it is asked for here, where it will be seen,
            // rather than on a settings page nobody opens. The review inbox
            // used to hold this spot; the Review tab's badge already says it.
            // v1.37.1: when capture has stopped, that comes first, with its fix.
            pulse?.let { problem ->
                PulseBanner(problem) {
                    when (problem.action) {
                        com.taskmind.core.CapturePulse.Action.FIX_NOTIFICATION_ACCESS -> runCatching {
                            pulseContext.startActivity(
                                com.taskmind.capture.NotificationCaptureService.settingsIntent()
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        com.taskmind.core.CapturePulse.Action.RETRY_NOW -> viewModel.retryCaptureNow()
                        com.taskmind.core.CapturePulse.Action.OPEN_HEALTH -> onOpenStatus()
                        com.taskmind.core.CapturePulse.Action.OPEN_PRIVACY,
                        com.taskmind.core.CapturePulse.Action.OPEN_PROVIDERS -> onOpenSettings()
                    }
                }
            }

            if (!state.ownNamesSet) {
                NameBanner(
                    title = "Tell TaskMind your name",
                    body = "So requests between other people in a group stop becoming your tasks.",
                    onClick = onOpenNameSettings,
                )
            } else if (!state.aboutMeSet) {
                NameBanner(
                    title = "Tell TaskMind about your work",
                    body = "Ten lines on your role, key people and what to ignore - the biggest single " +
                        "improvement to what becomes a task.",
                    onClick = onOpenNameSettings,
                )
            } else if (
                (state.view == TaskView.FOCUS || state.view == TaskView.AGENDA) &&
                state.cleanupWorthOffering(System.currentTimeMillis())
            ) {
                NameBanner(
                    title = "Tidy up your list",
                    body = listOfNotNull(
                        state.unfiled.size.takeIf { it > 0 }?.let { "$it with no matter" },
                        state.stale.size.takeIf { it > 0 }?.let { "$it untouched for 3 weeks" },
                    ).joinToString(", ").replaceFirstChar { it.uppercase() } + ". Nothing changes until you say so.",
                    onClick = {
                        viewModel.resetCleanup()
                        showCleanup = true
                    },
                )
            }

            ViewChips(state = state, views = views, onSelect = viewModel::setView)
            // v1.47: the person's categories one tap away, not behind the filter button.
            CategoryChips(areas = state.areas, selected = state.area, onSelect = viewModel::setArea)

            // Only what is actually narrowing the list, each with its own x.
            ActiveFilters(
                profile = state.profile,
                tag = state.tag,
                onClearProfile = { viewModel.setProfile(null) },
                onClearTag = { viewModel.setTag(null) },
                area = state.area,
                onClearArea = { viewModel.setArea(null) },
            )

            state.week?.let { WeekCard(it) }

            if (state.tasks.isEmpty()) {
                Empty(
                    title = state.view.emptyTitle,
                    body = state.view.emptyBody,
                    icon = Icons.Outlined.Inbox,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LazyColumn(
                    contentPadding = listContentPadding(),
                    verticalArrangement = Arrangement.spacedBy(Space.hair),
                ) {
                    // One row-builder, used flat or under section headers, so
                    // the two paths cannot drift apart.
                    fun LazyListScope.taskRows(rows: List<TaskEntity>) {
                        itemsIndexed(rows, key = { _, t -> t.id }) { index, task ->
                            SwipeableTaskRow(
                                rightAction = ui.swipeRight,
                                leftAction = ui.swipeLeft,
                                enabled = !state.selectionMode,
                                onAction = { action -> viewModel.runSwipe(task, action) },
                            ) {
                                TaskRow(
                                    task = task,
                                    first = index == 0,
                                    last = index == rows.lastIndex,
                                    reason = state.reasons[task.id],
                                    selected = task.id in state.selection,
                                    selectionMode = state.selectionMode,
                                    overdue = TaskFilters.sectionFor(task, System.currentTimeMillis()) ==
                                        TaskFilters.AgendaSection.OVERDUE,
                                    onClick = {
                                        if (state.selectionMode) {
                                            viewModel.toggleSelection(task.id)
                                        } else {
                                            onOpenTask(task.id)
                                        }
                                    },
                                    onLongClick = { viewModel.toggleSelection(task.id) },
                                    onOpenPerson = onOpenPerson,
                                    onToggleComplete = {
                                        if (task.status == TaskStatus.COMPLETED) {
                                            viewModel.reopen(task)
                                        } else {
                                            viewModel.complete(task)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // Overdue first: that is what someone opens the app to
                    // find out, and it is the thing a flat list buries.
                    fun LazyListScope.agendaRows(tasks: List<TaskEntity>) {
                        for ((section, rows) in TaskFilters.agenda(tasks, System.currentTimeMillis())) {
                            item(key = "section-${section.name}") {
                                val overdueSection = section == TaskFilters.AgendaSection.OVERDUE
                                SectionHeading(
                                    label = section.label,
                                    count = rows.size,
                                    urgent = overdueSection,
                                    action = if (overdueSection) "Move to today" else null,
                                    onAction = { viewModel.moveToToday(rows) },
                                )
                            }
                            taskRows(rows)
                        }
                    }

                    when {
                        // Focus is ranked, and the rank is the point, so no
                        // grouping applies. The rest is a tap away.
                        state.view == TaskView.FOCUS -> {
                            if (state.todayTasks.isNotEmpty()) {
                                item(key = "today-head") {
                                    SectionHeading(
                                        label = "Today",
                                        count = state.todayTasks.size,
                                        urgent = false,
                                        action = "Plan with twin",
                                        onAction = onPlanDay,
                                    )
                                }
                                taskRows(state.todayTasks)
                            } else {
                                item(key = "today-empty") {
                                    Column(Modifier.padding(horizontal = Space.edge, vertical = Space.step)) {
                                        Text(
                                            "Nothing on today's list yet. Add from the suggestions below or from Confirm - " +
                                                "or let the twin pick and time it around your meetings.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        TextButton(onClick = onPlanDay) { Text("Plan my day") }
                                    }
                                }
                            }
                            if (state.carriedTasks.isNotEmpty()) {
                                item(key = "carried-head") {
                                    SectionHeading(
                                        label = "Still open from earlier",
                                        count = state.carriedTasks.size,
                                        urgent = false,
                                        action = "Move to today",
                                        onAction = { viewModel.planToday(state.carriedTasks.map { it.id }) },
                                    )
                                }
                                taskRows(state.carriedTasks)
                            }
                            if (state.suggestedTasks.isNotEmpty()) {
                                item(key = "suggested-head") {
                                    SectionHeading(
                                        label = "Suggested",
                                        count = state.suggestedTasks.size,
                                        urgent = false,
                                        action = "Add all",
                                        onAction = { viewModel.planToday(state.suggestedTasks.map { it.id }) },
                                    )
                                }
                                items(state.suggestedTasks, key = { "s-${it.id}" }) { task ->
                                    SuggestRow(
                                        task = task,
                                        reason = state.reasons[task.id],
                                        onAdd = { viewModel.planToday(listOf(task.id)) },
                                        onOpen = { onOpenTask(task.id) },
                                    )
                                }
                            }
                            if (state.laterCount > 0) {
                                item(key = "focus-later") {
                                    TextButton(
                                        onClick = { viewModel.setView(TaskView.AGENDA) },
                                        modifier = Modifier.padding(horizontal = Space.step),
                                    ) { Text("${state.laterCount} more for later - see Agenda") }
                                }
                            }
                        }

                        state.view == TaskView.PEOPLE -> {
                            items(state.people, key = { "person-${it.name.lowercase()}" }) { person ->
                                PersonRow(
                                    person = person,
                                    onClick = { onOpenPerson(person.name) },
                                )
                            }
                        }

                        // Bundling wins over the agenda when it is on: the two
                        // answer different questions and stacking both would
                        // put a task under two headings at once.
                        state.group == GroupMode.RELATED -> {
                            for (group in state.bundles) {
                                item(key = "bundle-${group.bundle.key}") {
                                    BundleHeading(
                                        group = group,
                                        onCompleteAll = { viewModel.completeBundle(group) },
                                    )
                                }
                                taskRows(group.tasks)
                            }
                            if (state.unbundled.isNotEmpty()) {
                                if (state.bundles.isNotEmpty()) {
                                    item(key = "section-loose") {
                                        SectionHeading(
                                            label = "On their own",
                                            count = state.unbundled.size,
                                            urgent = false,
                                        )
                                    }
                                }
                                taskRows(state.unbundled)
                            }
                        }

                        // Matters first, then everything else the way it would
                        // have been shown anyway. With no matters yet this is
                        // the ordinary agenda.
                        state.group == GroupMode.MATTER && state.matters.isNotEmpty() -> {
                            for (matter in state.matters) {
                                item(key = "matter-${matter.id}") {
                                    Column {
                                        SectionHeading(label = matter.name, count = matter.tasks.size, urgent = false)
                                        matter.summary?.let {
                                            Text(
                                                it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = Space.edge).padding(bottom = Space.tight),
                                            )
                                        }
                                    }
                                }
                                taskRows(matter.tasks)
                            }
                            if (state.unmattered.isNotEmpty()) {
                                if (state.view == TaskView.AGENDA) {
                                    agendaRows(state.unmattered)
                                } else {
                                    item(key = "section-no-matter") {
                                        SectionHeading(label = "No matter yet", count = state.unmattered.size, urgent = false)
                                    }
                                    taskRows(state.unmattered)
                                }
                            }
                        }

                        state.view == TaskView.AGENDA -> agendaRows(state.tasks)

                        else -> taskRows(state.tasks)
                    }
                }
            }
        }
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
                scope.launch { snackbarHostState.showSnackbar(if (n == 1) "Added 1 task" else "Added $n tasks") }
            },
        )
    }

    if (showCleanup) {
        CleanupSheet(
            state = state,
            cleanup = cleanup,
            onDismiss = { showCleanup = false },
            onSuggest = viewModel::suggestMatters,
            onApply = viewModel::applyMatters,
            onDrop = viewModel::dropStale,
            onSnooze = {
                viewModel.snoozeCleanup()
                showCleanup = false
            },
        )
    }

    if (showFilters) {
        FilterSheet(
            state = state,
            onDismiss = { showFilters = false },
            onProfile = viewModel::setProfile,
            onSort = viewModel::setSort,
            onGroup = viewModel::setGroup,
            onTag = viewModel::setTag,
            onArea = viewModel::setArea,
        )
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
}
