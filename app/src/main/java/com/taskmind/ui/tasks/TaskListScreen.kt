package com.taskmind.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.InputChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.taskmind.ui.design.PersonBadge
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.Priority
import com.taskmind.core.WeeklyReview
import com.taskmind.core.Cleanup
import com.taskmind.ui.braindump.BrainDumpSheet
import androidx.compose.material.icons.outlined.EditNote
import com.taskmind.core.FollowUp
import com.taskmind.core.Standing
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.CountPill
import com.taskmind.ui.design.Empty
import com.taskmind.prefs.UiPreferences
import com.taskmind.profiles.Profile
import com.taskmind.tagging.AutoTagger
import com.taskmind.ui.design.MetaChip
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.Touch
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
    /**
     * The views this screen offers (v1.39). On the Tasks tab Today and People
     * are left out: each has a tab of its own.
     */
    views: List<TaskView> = TaskView.entries,
    /** Open on this view, e.g. Waiting on from Today's "See all". */
    startView: TaskView? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(startView, views) {
        val target = startView ?: views.firstOrNull { it == TaskView.AGENDA } ?: views.first()
        if (startView != null || state.view !in views) viewModel.setView(target)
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
                    title = { Text("Tasks", style = MaterialTheme.typography.headlineMedium) },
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
                                            "Nothing on today's list yet. Add from the suggestions below or from the Inbox - " +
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

/**
 * One task.
 *
 * The old row gave the title, the date, the priority dot and the source equal
 * visual weight, so none of them stood out. Here the title is the only thing
 * at full contrast; everything else is support, and the single loud element -
 * the red edge on an overdue row - is reserved for the one state that needs
 * to interrupt someone scrolling past.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TaskRow(
    task: TaskEntity,
    /** First and last in their section: those corners are fully round (v1.40). */
    first: Boolean = true,
    last: Boolean = true,
    /** Why the task is in Focus; null elsewhere. */
    reason: String? = null,
    selected: Boolean,
    selectionMode: Boolean,
    overdue: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleComplete: () -> Unit,
    /** v1.41: the person under the title opens their page. */
    onOpenPerson: (String) -> Unit = {},
) {
    val done = task.status == TaskStatus.COMPLETED
    // v1.40: rows sit on white, joined into one rounded block per section -
    // the outer corners round, the inner ones nearly square.
    val outer = Radius.card
    val inner = 6.dp
    val shape = RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner,
    )
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest

    Surface(
        color = container,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge)
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            Modifier
                .heightIn(min = 64.dp)
                .padding(start = Space.tight, end = Space.edge, top = Space.tight, bottom = Space.tight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The tick: a ring in the priority colour (red when late), filled
            // when done. 48dp to hit, 24dp to see.
            val ring = priorityColor(task.priority, overdue && !done)
            Box(
                Modifier
                    .size(Touch.min)
                    .clip(CircleShape)
                    .clickable(
                        onClickLabel = if (done) "Reopen" else "Mark done",
                        role = Role.Checkbox,
                        enabled = !selectionMode,
                        onClick = onToggleComplete,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .size(24.dp)
                            .border(2.dp, ring, CircleShape),
                    )
                }
            }

            Column(Modifier.weight(1f).padding(vertical = Space.snug)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (reason != null && !done) {
                    Text(
                        reason,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                // One line under the title: when, and who it is with - their
                // badge and name. The app, the source and the topic are on
                // the task's own screen.
                val who = remember(task.id, task.title, task.sourceLabel) {
                    TaskFilters.autoTags(task)
                        .firstOrNull { it.kind == AutoTagger.Kind.PERSON || it.kind == AutoTagger.Kind.GROUP }
                }
                val maybeDone = FollowUp.MAYBE_DONE_TAG in task.tags && !done
                if (task.dueAt != null || who != null || maybeDone) {
                    Spacer(Modifier.height(Space.hair))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    ) {
                        task.dueAt?.let { due ->
                            Text(
                                text = DateFormats.due(due),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (overdue && !done) FontWeight.Bold else FontWeight.Medium,
                                color = if (overdue && !done) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        who?.let { tag ->
                            val isPerson = tag.kind == AutoTagger.Kind.PERSON
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.chip))
                                    .clickable(enabled = isPerson && !selectionMode, onClickLabel = "Open ${tag.value}") {
                                        onOpenPerson(tag.value)
                                    },
                            ) {
                                PersonBadge(tag.value, size = 18.dp)
                                Spacer(Modifier.width(Space.tight))
                                Text(
                                    tag.value.take(22),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (maybeDone) {
                            MetaChip(text = "Maybe done?", color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Everything that narrows or orders the list, in one place.
 *
 * Profile, sort, grouping and tags were a sort menu plus three rows of chips
 * permanently above the list - on a phone, a third of the screen before the
 * first task. They change rarely, so they live here; the list shows only what
 * is currently switched on (see [ActiveFilters]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    state: TaskListUiState,
    onDismiss: () -> Unit,
    onProfile: (Profile?) -> Unit,
    onSort: (SortMode) -> Unit,
    onGroup: (GroupMode) -> Unit,
    onTag: (String?) -> Unit,
    onArea: (String?) -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            SheetLabel("Show")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                FilterChip(selected = state.profile == null, onClick = { onProfile(null) }, label = { Text("Everything") })
                Profile.entries.forEach { profile ->
                    FilterChip(
                        selected = state.profile == profile,
                        onClick = { onProfile(if (state.profile == profile) null else profile) },
                        label = { Text(profile.label) },
                    )
                }
            }

            SheetLabel("Sort by")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                SortMode.entries.forEach { mode ->
                    FilterChip(selected = state.sort == mode, onClick = { onSort(mode) }, label = { Text(mode.label) })
                }
            }

            if (state.areas.isNotEmpty()) {
                SheetLabel("Category")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    FilterChip(selected = state.area == null, onClick = { onArea(null) }, label = { Text("All categories") })
                    state.areas.forEach { area ->
                        FilterChip(
                            selected = state.area == area,
                            onClick = { onArea(if (state.area == area) null else area) },
                            label = { Text(area) },
                        )
                    }
                }
            }

            SheetLabel("Group")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                GroupMode.entries.forEach { mode ->
                    FilterChip(selected = state.group == mode, onClick = { onGroup(mode) }, label = { Text(mode.label) })
                }
            }

            // Only tags the app worked out itself, and only ones that occur in
            // this view - a tag outlives its last task by not a second.
            if (state.tagCloud.isNotEmpty()) {
                SheetLabel("People, groups and topics")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    verticalArrangement = Arrangement.spacedBy(Space.tight),
                ) {
                    state.tagCloud.forEach { tag ->
                        val isOn = state.tag?.equals(tag.value, ignoreCase = true) == true
                        FilterChip(
                            selected = isOn,
                            onClick = { onTag(if (isOn) null else tag.value) },
                            label = { Text(tag.value) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Space.step, bottom = Space.tight),
    )
}

/** The filters currently narrowing the list, each removable in one tap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveFilters(
    profile: Profile?,
    tag: String?,
    onClearProfile: () -> Unit,
    onClearTag: () -> Unit,
    area: String? = null,
    onClearArea: () -> Unit = {},
) {
    if (profile == null && tag == null && area == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.step),
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        profile?.let {
            InputChip(
                selected = true,
                onClick = onClearProfile,
                label = { Text(it.label) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Show everything", modifier = Modifier.size(16.dp)) },
            )
        }
        tag?.let {
            InputChip(
                selected = true,
                onClick = onClearTag,
                label = { Text(it) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Clear filter", modifier = Modifier.size(16.dp)) },
            )
        }
        area?.let {
            InputChip(
                selected = true,
                onClick = onClearArea,
                label = { Text(it) },
                trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "All categories", modifier = Modifier.size(16.dp)) },
            )
        }
    }
}

/**
 * Tags are coloured by what they tell you, not by which tag they are.
 *
 * Who said it is the thing the eye should land on; how it arrived is
 * background. Same reasoning as the priority bar - the colour carries a rank,
 * so the row can be scanned instead of read.
 */
@Composable
private fun tagColor(kind: AutoTagger.Kind): Color = when (kind) {
    AutoTagger.Kind.PERSON -> MaterialTheme.colorScheme.primary
    AutoTagger.Kind.GROUP -> MaterialTheme.colorScheme.tertiary
    AutoTagger.Kind.TOPIC, AutoTagger.Kind.TYPE -> MaterialTheme.colorScheme.secondary
    AutoTagger.Kind.APP, AutoTagger.Kind.SOURCE -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Overdue overrides priority: the deadline is the more urgent fact. */
@Composable
private fun priorityColor(priority: Priority, overdue: Boolean): Color = when {
    overdue -> MaterialTheme.colorScheme.error
    priority == Priority.HIGH -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
    priority == Priority.MEDIUM -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
}

/** A suggestion for today: the task, why it is suggested, and one tap to add it. */
@Composable
private fun SuggestRow(task: TaskEntity, reason: String?, onAdd: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .heightIn(min = Touch.min)
            .padding(start = Space.edge, end = Space.snug, top = Space.tight, bottom = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(reason, task.dueAt?.let { DateFormats.due(it) }, task.area)
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString("  \u00b7  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        TextButton(onClick = onAdd) { Text("+ Today") }
    }
}

/** One person in the People view: what you owe them, what they owe you. */
@Composable
private fun PersonRow(person: Standing.Person, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radius.row),
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.snug)
            .clickable(onClick = onClick),
    ) {
        Column(
            Modifier
                .heightIn(min = Touch.min)
                .padding(horizontal = Space.step, vertical = Space.snug),
        ) {
            Text(person.name, style = MaterialTheme.typography.bodyLarge)
            val owed = listOfNotNull(
                person.youOwe.takeIf { it > 0 }?.let { "You owe $it" },
                person.theyOwe.takeIf { it > 0 }?.let { "they owe you $it" },
            ).joinToString(", ").replaceFirstChar { it.uppercase() }
            Text(
                listOfNotNull(owed, person.next).joinToString(" - "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionHeading(
    label: String,
    count: Int,
    urgent: Boolean,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.edge + Space.tight, end = Space.edge, top = Space.edge, bottom = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // v1.40: a bold heading with its count, like the other tabs' sections.
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(Space.snug))
        CountPill(count, color)
        if (action != null) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/**
 * A bundle's heading, with the one action the whole feature exists for.
 *
 * The reason line is not decoration. The app decided these belong together,
 * and a grouping that cannot say why is one nobody will trust enough to hit
 * "Complete all" on.
 */
@Composable
private fun BundleHeading(group: TaskBundles.Group, onCompleteAll: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.edge, end = Space.snug, top = Space.step, bottom = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Link,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(Space.snug))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = group.bundle.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(Space.snug))
                CountPill(group.tasks.size, MaterialTheme.colorScheme.primary)
            }
            Text(
                text = group.bundle.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onCompleteAll) { Text("Complete all") }
    }
}

/** What is stopping capture, in the error colours, with the one button that fixes it (v1.37.1). */
@Composable
private fun PulseBanner(problem: com.taskmind.core.CapturePulse.Problem, onAction: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge)) {
            Text(
                problem.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                problem.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onAction) { Text(problem.actionLabel) }
        }
    }
}

/**
 * Asks for the user's name until it has one.
 *
 * The only banner on this screen: everything about group chats depends on it,
 * and it was previously a card on a Status screen nothing in the app linked to.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NameBanner(title: String, body: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Row(
            Modifier.padding(Space.edge),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(Space.step))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
            }
        }
    }
}

/** The last seven days, at the top of the Done view. */
@Composable
private fun WeekCard(week: WeeklyReview.Summary) {
    Surface(
        shape = RoundedCornerShape(Radius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    ) {
        Column(Modifier.padding(Space.edge)) {
            Text("This week", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(week.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            week.lines().forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionBar(
    count: Int,
    onClear: () -> Unit,
    onComplete: () -> Unit,
    onDelete: () -> Unit,
    /** v1.41: select everything the screen shows; hidden once all are. */
    onSelectAll: (() -> Unit)? = null,
    /** Put the selection on today's list. */
    onToday: (() -> Unit)? = null,
    /** v1.47: file the selection under a category. */
    onCategory: (() -> Unit)? = null,
) {
    TopAppBar(
        title = { Text("$count selected") },
        navigationIcon = {
            IconButton(onClick = onClear) {
                Icon(Icons.Outlined.Close, contentDescription = "Clear selection")
            }
        },
        actions = {
            if (onSelectAll != null) {
                IconButton(onClick = onSelectAll) {
                    Icon(Icons.Outlined.SelectAll, contentDescription = "Select all")
                }
            }
            if (onToday != null) {
                IconButton(onClick = onToday) {
                    Icon(Icons.Outlined.Today, contentDescription = "Put on today's list")
                }
            }
            if (onCategory != null) {
                IconButton(onClick = onCategory) {
                    Icon(Icons.Outlined.Category, contentDescription = "Set category")
                }
            }
            IconButton(onClick = onComplete) {
                Icon(Icons.Outlined.DoneAll, contentDescription = "Complete selected")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete selected")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    // The field keeps its own text. The list is worked out off the main
    // thread, and a field fed back from that would lose letters typed faster
    // than the list can catch up.
    var text by rememberSaveable { mutableStateOf(query) }
    TextField(
        value = text,
        onValueChange = {
            text = it
            onQuery(it)
        },
        placeholder = { Text("Search, or ask a question") },
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "Close search")
            }
        },
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        shape = RoundedCornerShape(Radius.card),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.edge, vertical = Space.snug),
    )
}

/** "All" and one chip per category (v1.47), under the view chips; a tap again clears it. */
@Composable
private fun CategoryChips(areas: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    if (areas.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.step),
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("All") })
        areas.forEach { name ->
            val on = selected.equals(name, ignoreCase = true)
            FilterChip(
                selected = on,
                onClick = { onSelect(if (on) null else name) },
                label = { Text(name) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewChips(state: TaskListUiState, views: List<TaskView>, onSelect: (TaskView) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.step, vertical = Space.tight),
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        views.forEach { view ->
            val count = state.counts[view] ?: 0
            FilterChip(
                selected = state.view == view,
                onClick = { onSelect(view) },
                label = { Text(if (count > 0) "${view.label}  $count" else view.label) },
            )
        }
    }
}

/** Three words or more, or a question mark: worth offering to ask. */
private fun looksLikeQuestion(query: String): Boolean {
    val q = query.trim()
    return q.endsWith("?") || q.split(Regex("\\s+")).size >= 3
}

/**
 * The tidy-up: file open tasks under matters, and drop the stale ones.
 *
 * Every change is shown before it is made and each row can be unticked.
 * Dropping archives, so a dropped task is still under Done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CleanupSheet(
    state: TaskListUiState,
    cleanup: CleanupState,
    onDismiss: () -> Unit,
    onSuggest: () -> Unit,
    onApply: (List<Cleanup.Assignment>) -> Unit,
    onDrop: (List<String>) -> Unit,
    onSnooze: () -> Unit,
) {
    // Ticked by default: the point is to clear the list, and unticking the
    // odd exception is less work than ticking forty rows.
    var unticked by remember(cleanup.suggestions) { mutableStateOf(emptySet<String>()) }
    var keepStale by remember(state.stale.size) { mutableStateOf(emptySet<String>()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            Text("Tidy up", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            cleanup.message?.let {
                Spacer(Modifier.height(Space.snug))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            cleanup.error?.let {
                Spacer(Modifier.height(Space.snug))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            // -- matters -------------------------------------------------
            SheetLabel("File into matters")
            val suggestions = cleanup.suggestions
            when {
                cleanup.busy -> Text("Sorting ${state.unfiled.size} tasks…", style = MaterialTheme.typography.bodyMedium)
                suggestions == null -> {
                    Text(
                        if (state.unfiled.isEmpty()) {
                            "Every open task is already under a matter, or typed by you."
                        } else {
                            "${state.unfiled.size} open tasks have no matter. TaskMind can suggest one for each " +
                                "- one AI call, titles and who they are from only. You see every suggestion first."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.unfiled.isNotEmpty()) {
                        TextButton(onClick = onSuggest) { Text("Suggest matters") }
                    }
                }
                suggestions.isEmpty() -> Text(
                    "Nothing to group - these look like one-off tasks, which is fine.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    suggestions.groupBy { it.matter }.forEach { (matter, rows) ->
                        Text(
                            matter + if (rows.first().matterId == null) "  (new)" else "",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = Space.snug),
                        )
                        rows.forEach { a ->
                            CheckRow(
                                text = a.title,
                                checked = a.taskId !in unticked,
                                onChecked = { on -> unticked = if (on) unticked - a.taskId else unticked + a.taskId },
                            )
                        }
                    }
                    val accepted = suggestions.filter { it.taskId !in unticked }
                    TextButton(onClick = { onApply(accepted) }, enabled = accepted.isNotEmpty()) {
                        Text("File ${accepted.size}")
                    }
                }
            }

            // -- stale ---------------------------------------------------
            SheetLabel("Untouched for 3 weeks")
            if (state.stale.isEmpty()) {
                Text(
                    "Nothing has gone stale.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Not urgent, not due soon, and nobody has chased them. Dropped tasks stay under Done.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.stale.forEach { t ->
                    CheckRow(
                        text = t.title,
                        checked = t.id !in keepStale,
                        onChecked = { on -> keepStale = if (on) keepStale - t.id else keepStale + t.id },
                    )
                }
                val drop = state.stale.map { it.id }.filter { it !in keepStale }
                TextButton(onClick = { onDrop(drop) }, enabled = drop.isNotEmpty()) { Text("Drop ${drop.size}") }
            }

            Spacer(Modifier.height(Space.step))
            TextButton(onClick = onSnooze) { Text("Not now - ask again next week") }
        }
    }
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Touch.min)
            .clickable { onChecked(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChecked)
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
