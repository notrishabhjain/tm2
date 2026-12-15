package com.taskmind.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.taskmind.core.SmartReminder
import com.taskmind.contacts.ContactLookup
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.core.ChatContext
import com.taskmind.core.FollowUp
import com.taskmind.core.Priority
import com.taskmind.data.db.entity.ProjectEntity
import com.taskmind.core.Recurrence
import com.taskmind.core.SourceType
import com.taskmind.core.TaskStatus
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.design.MetaChip
import com.taskmind.ui.design.Radius
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.Touch
import com.taskmind.ui.theme.PriorityStyle

/**
 * Spec 16 - provenance is the differentiator.
 *
 * Every auto-created task shows the contact, app or call and the timestamp; the
 * evidence quote is displayed here; the engine that produced it is named; and
 * tapping through reaches the originating message text or transcript excerpt -
 * for as long as retention keeps it (spec 6.3).
 *
 * Laid out as one dense page rather than a column of large cards. The previous
 * version wrapped every group in its own raised card, which cost roughly a
 * third of the screen in padding and pushed the provenance - the reason to open
 * this screen at all - below two scrolls of chrome. Here the facts sit in tight
 * label/value rows, the controls are inline, and everything that can be
 * summarised in a chip is a chip.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskDetailScreen(
    taskId: String,
    viewModel: TaskDetailViewModel,
    onBack: () -> Unit,
    onOpenTask: (String) -> Unit = {},
    /** Someone owes the user this: draft them a nudge, on the twin's screen. */
    onNudge: (String) -> Unit = {},
    /** v1.41: the person it came from - their page, with everything open between you. */
    onOpenPerson: (String) -> Unit = {},
) {
    LaunchedEffect(taskId) { viewModel.load(taskId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var newSubTask by remember { mutableStateOf("") }
    var editingNotes by remember { mutableStateOf<String?>(null) }
    var showOriginal by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var editingWhen by remember { mutableStateOf(false) }
    var muteOffer by remember { mutableStateOf<String?>(null) }
    var pickingMatter by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.delete(); onBack() }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete")
                    }
                },
            )
        },
    ) { padding ->
        val task = state.task
        if (state.notFound || task == null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(Space.section),
            ) {
                Text(if (state.loading) "Loading..." else "That task no longer exists.")
            }
            return@Scaffold
        }

        val done = task.status == TaskStatus.COMPLETED
        val overdue = !done && DateFormats.isOverdue(task.dueAt)
        val priorityColor = PriorityStyle.color(task.priority, isSystemInDarkTheme())

        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.breath),
        ) {
            // -- headline ---------------------------------------------------
            //
            // Title, then everything that can be said in one word, as chips.
            // A reader who only looks at the top of this screen should already
            // know when it is due, how urgent it is and where it came from.
            Spacer(Modifier.height(Space.snug))
            Row {
                // The same accent bar the list uses, so a task looks like
                // itself on both screens.
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(3.dp)
                        .height(28.dp)
                        .background(priorityColor, RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(Space.step))
                // Tap to rename. Captured titles are the model's wording, and
                // fixing one used to mean the web app or delete-and-retype.
                Text(
                    task.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (done) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClickLabel = "Rename") { renaming = task.title },
                )
                IconButton(onClick = { renaming = task.title }) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "Rename",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Spacer(Modifier.height(Space.snug))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.tight),
                verticalArrangement = Arrangement.spacedBy(Space.tight),
            ) {
                // v1.41: each chip does what it names - the date opens the
                // date, the source opens the person.
                MetaChip(
                    text = if (task.dueAt == null) "No date" else DateFormats.due(task.dueAt),
                    color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(onClickLabel = "Change date and reminder") { editingWhen = true },
                )
                MetaChip(PriorityStyle.label(task.priority), color = priorityColor)
                if (done) MetaChip("Completed", color = MaterialTheme.colorScheme.primary)
                val chipPerson = com.taskmind.tagging.AutoTagger.parseLabel(task.sourceType, task.sourceLabel)
                    .let { p -> p.person?.takeIf { p.group == null } }
                task.sourceLabel?.takeIf { it.isNotBlank() }?.let {
                    MetaChip(
                        it,
                        modifier = Modifier.clickable(enabled = chipPerson != null, onClickLabel = "Open $chipPerson") {
                            chipPerson?.let(onOpenPerson)
                        },
                    )
                }
                task.tags.filter { it != FollowUp.MAYBE_DONE_TAG }.forEach { MetaChip("#$it") }
            }

            // -- whose move (v1.39) -----------------------------------------
            // A captured task can be wrong about whose it is. Saying so is
            // one tap here: theirs makes it a Waiting on task titled for them.
            if (task.sourceType != SourceType.MANUAL && !done) {
                val theirs = com.taskmind.core.WaitingOn.matches(task.title, task.tags)
                val parsed = com.taskmind.tagging.AutoTagger.parseLabel(task.sourceType, task.sourceLabel)
                val who = parsed.person?.takeIf { parsed.group == null }
                Spacer(Modifier.height(Space.step))
                Text(
                    "Whose move",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.tight))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !theirs,
                        onClick = { if (theirs) viewModel.setOwner(mine = true) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text("Mine") }
                    SegmentedButton(
                        selected = theirs,
                        onClick = { if (!theirs) viewModel.setOwner(mine = false) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) {
                        Text(
                            who?.let { com.taskmind.core.PersonMatch.firstName(it) + "'s" } ?: "Theirs",
                            maxLines = 1,
                        )
                    }
                }
            }

            // -- maybe done ------------------------------------------------
            // A message suggested this has been taken care of. The app never
            // closes a task on its own word; it asks, once, here.
            if (state.maybeDone) {
                Spacer(Modifier.height(Space.step))
                Surface(
                    shape = RoundedCornerShape(Radius.row),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(Space.step)) {
                        Text("Maybe done?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val why = task.notes?.lines()?.lastOrNull { it.endsWith("maybe done?") }?.removeSuffix(" - maybe done?")
                        Text(
                            why ?: "A later message suggests this has been taken care of.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                            TextButton(onClick = { viewModel.complete() }) { Text("Mark done") }
                            TextButton(onClick = { viewModel.stillOpen() }) { Text("Still open") }
                        }
                    }
                }
            }

            // -- the one action worth a button -------------------------------
            Spacer(Modifier.height(Space.step))
            Button(
                onClick = { if (done) viewModel.reopen() else viewModel.complete() },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.snug))
                Text(if (done) "Reopen" else "Mark complete")
            }

            // Everything else you would do from here, in one wrapped row of
            // quiet buttons: later, get back to the person, put it on the
            // calendar, or say it is not yours. These used to be three
            // separate rows, and the person-facing ones did not exist.
            if (!done) {
                val contact = state.contact
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                    if (com.taskmind.core.WaitingOn.matches(task.title, task.tags)) {
                        TextButton(onClick = { onNudge(task.id) }) { Text("Draft a nudge") }
                    } else if (contact?.person != null) {
                        TextButton(onClick = { onNudge(task.id) }) { Text("Draft a reply") }
                    }
                    TextButton(onClick = { viewModel.snooze(HOUR) }) { Text("In 1 hour") }
                    TextButton(onClick = { viewModel.snooze(24 * HOUR) }) { Text("Tomorrow") }
                    val number = contact?.number
                    val firstName = contact?.person?.substringBefore(' ')
                    if (number != null) {
                        TextButton(onClick = { ContactLookup.dial(context, number) }) {
                            Text(if (firstName != null) "Call $firstName" else "Call")
                        }
                        if (contact?.chatApp != null) {
                            TextButton(onClick = { ContactLookup.whatsapp(context, number) }) { Text("WhatsApp") }
                        }
                    } else if (contact?.chatApp != null) {
                        // A group, or a sender not in the phone book: the chat
                        // cannot be linked to, but the app can be opened.
                        TextButton(onClick = { ContactLookup.openApp(context, contact.chatApp) }) {
                            Text("Open WhatsApp")
                        }
                    }
                    task.dueAt?.let { due ->
                        TextButton(onClick = { ContactLookup.addToCalendar(context, task.title, task.notes, due) }) {
                            Text("Add to calendar")
                        }
                    }
                    // Captured tasks can be wrong about whose they are (v1.39):
                    // one tap turns it into the other person's Waiting on
                    // task, or back into yours. "Not a task" is a delete plus,
                    // for a group, the chance to stop reading it.
                    if (task.sourceType != SourceType.MANUAL) {
                        TextButton(
                            onClick = {
                                viewModel.notMine { group ->
                                    if (group == null) onBack() else muteOffer = group
                                }
                            },
                        ) { Text("Not a task") }
                    }
                }
            }

            // -- the facts ---------------------------------------------------
            Rule()
            // The date and the reminder are one tappable block: changing when
            // something is due is the edit people make most.
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .clickable(onClickLabel = "Change date and reminder") { editingWhen = true }
                    .padding(horizontal = Space.edge, vertical = Space.step),
            ) {
                Fact(
                    "Due",
                    task.dueAt?.let { DateFormats.dueLong(it) } ?: "No date - tap to set one",
                    if (overdue) MaterialTheme.colorScheme.error else null,
                )
                Fact("Reminder", task.reminderAt?.let { DateFormats.full(it) } ?: "None")
                Text(
                    "Change",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = Space.tight),
                )
            }
            Recurrence.describe(task.recurrenceRule)?.let { Fact("Repeats", it) }
            Spacer(Modifier.height(Space.snug))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .clickable(onClickLabel = "Change matter") { pickingMatter = true }
                    .padding(horizontal = Space.edge, vertical = Space.step),
            ) {
                Fact("Matter", state.matterName ?: "None - tap to file it under one")
            }
            if (!done) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    FilterChip(
                        selected = state.onToday,
                        onClick = { viewModel.setToday(!state.onToday) },
                        label = { Text(if (state.onToday) "On today's list" else "Add to today") },
                    )
                    state.areas.forEach { area ->
                        FilterChip(
                            selected = task.area == area,
                            onClick = { viewModel.setArea(if (task.area == area) null else area) },
                            label = { Text(area) },
                        )
                    }
                }
            }
            task.completedAt?.let { Fact("Completed", DateFormats.full(it)) }

            // -- priority ----------------------------------------------------
            Rule()
            Label("Priority")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                Priority.entries.forEach { option ->
                    FilterChip(
                        selected = task.priority == option,
                        onClick = { viewModel.setPriority(option) },
                        label = { Text(PriorityStyle.label(option)) },
                    )
                }
            }

            // -- sub-tasks ---------------------------------------------------
            Rule()
            Label(
                "Sub-tasks",
                trailing = if (state.subTasks.isEmpty()) {
                    null
                } else {
                    "${state.subTasks.count { it.status == TaskStatus.COMPLETED }} of ${state.subTasks.size} done"
                },
            )
            state.subTasks.forEach { sub ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Touch.min),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = sub.status == TaskStatus.COMPLETED,
                        onCheckedChange = { viewModel.completeSubTask(sub) },
                    )
                    Text(
                        sub.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (sub.status == TaskStatus.COMPLETED) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                OutlinedTextField(
                    value = newSubTask,
                    onValueChange = { newSubTask = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Add a sub-task") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = {
                        if (newSubTask.isNotBlank()) {
                            viewModel.addSubTask(newSubTask.trim())
                            newSubTask = ""
                        }
                    },
                    enabled = newSubTask.isNotBlank(),
                ) {
                    Text("Add")
                }
            }

            // -- related -----------------------------------------------------
            // Only when there is something to say. A heading reading "Related"
            // above nothing is the app telling you it found no connections,
            // which is not worth a line on a screen this dense.
            if (state.related.isNotEmpty()) {
                Rule()
                Label("Related", trailing = state.relatedReason)
                state.related.forEach { other ->
                    RelatedRow(
                        title = other.title,
                        meta = DateFormats.due(other.dueAt),
                        icon = Icons.Outlined.Link,
                        onClick = { onOpenTask(other.id) },
                    )
                }
                Spacer(Modifier.height(Space.snug))
                FilledTonalButton(
                    onClick = {
                        viewModel.completeBundle()
                        onBack()
                    },
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Space.snug))
                    Text("Complete all ${state.related.size + 1}")
                }
            }

            // -- possible duplicates -----------------------------------------
            // Shown as a question and never acted on by itself. The app has
            // been wrong about what a message meant before, and quietly
            // merging two tasks would destroy the evidence that says which
            // reading was right.
            if (state.duplicates.isNotEmpty()) {
                Rule()
                Label("Possible duplicate")
                Text(
                    "This looks like the same thing as the task below. If it is, delete " +
                        "whichever one you do not want - nothing is merged automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.snug))
                state.duplicates.forEach { other ->
                    RelatedRow(
                        title = other.title,
                        meta = DateFormats.due(other.dueAt),
                        icon = Icons.Outlined.ContentCopy,
                        onClick = { onOpenTask(other.id) },
                    )
                }
            }

            // -- notes -------------------------------------------------------
            Rule()
            Label("Notes")
            val notes = editingNotes ?: task.notes.orEmpty()
            OutlinedTextField(
                value = notes,
                onValueChange = { editingNotes = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                placeholder = { Text("Anything worth remembering") },
                textStyle = MaterialTheme.typography.bodyMedium,
            )
            if (editingNotes != null && editingNotes != task.notes.orEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    TextButton(onClick = {
                        viewModel.save(task.copy(notes = editingNotes?.ifBlank { null }))
                        editingNotes = null
                    }) {
                        Text("Save")
                    }
                    TextButton(onClick = { editingNotes = null }) { Text("Discard") }
                }
            }

            // -- where it came from ---------------------------------------
            // The quote stays in view: it is the reason the task exists. The
            // rest - which engine, how confident, when it was captured, the
            // original text - is for checking the app's work, so it folds
            // away behind one line instead of filling the bottom half.
            if (task.evidence != null) {
                Rule()
                Label("Where this came from")
                val quotePerson = com.taskmind.tagging.AutoTagger.parseLabel(task.sourceType, task.sourceLabel)
                    .let { p -> p.person?.takeIf { p.group == null } }
                Surface(
                    shape = RoundedCornerShape(Radius.card),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.card))
                        .clickable(enabled = quotePerson != null, onClickLabel = "Open $quotePerson") { quotePerson?.let(onOpenPerson) },
                ) {
                    Column(Modifier.padding(Space.edge)) {
                        // v1.40: who said it and where, with their badge, then their words.
                        val who = com.taskmind.intake.AlertCopy.from(task.sourceType, task.sourceLabel)
                        val where = com.taskmind.intake.AlertCopy.source(task.sourceType, task.sourceApp)
                        if (who != null || where != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                who?.let {
                                    com.taskmind.ui.design.PersonBadge(it, size = 28.dp)
                                    Spacer(Modifier.width(Space.snug))
                                    Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                                where?.let {
                                    Text(
                                        (if (who != null) " \u00b7 " else "") + it,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(Space.snug))
                        }
                        Text(
                            "\u201c${task.evidence}\u201d",
                            style = MaterialTheme.typography.bodyLarge,
                            fontStyle = FontStyle.Italic,
                        )
                        if (who == null) {
                            task.sourceLabel?.takeIf { it.isNotBlank() }?.let { from ->
                                Spacer(Modifier.height(Space.tight))
                                Text(
                                    from,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Rule()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showOriginal = !showOriginal }
                    .heightIn(min = Touch.min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (showOriginal) "Fewer details" else "More details",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(Space.tight))
                Icon(
                    if (showOriginal) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (showOriginal) {
                Fact("Created", DateFormats.full(task.createdAt))
                Fact("Updated", DateFormats.full(task.updatedAt))
                if (task.sourceType != SourceType.MANUAL) {
                    Fact("Source", task.sourceType.name.lowercase())
                    task.sourceApp?.takeIf { it.isNotBlank() }?.let { Fact("App", it) }
                    task.confidence?.let { Fact("Confidence", "%.0f%%".format(it * 100)) }
                    task.inferenceOrigin?.let { Fact("Engine", it) }
                    state.rawCapture?.let { Fact("Captured", "${DateFormats.full(it.occurredAt)} IST") }
                    val original = state.rawCapture?.rawText
                    Spacer(Modifier.height(Space.snug))
                    if (original != null) {
                        Label("Original")
                        Text(
                            original,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = Space.step),
                        )
                    } else {
                        Text(
                            "The original message or transcript has been cleared by your retention " +
                                "setting. The quote above is kept for good.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    muteOffer?.let { group ->
        AlertDialog(
            onDismissRequest = {
                muteOffer = null
                onBack()
            },
            title = { Text("Removed") },
            text = { Text("Stop creating tasks from the group \"$group\"? You can undo this in Settings → You and your chats.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.muteGroup(group)
                    muteOffer = null
                    onBack()
                }) { Text("Stop watching") }
            },
            dismissButton = {
                TextButton(onClick = {
                    muteOffer = null
                    onBack()
                }) { Text("Just this one") }
            },
        )
    }

    val task = state.task
    if (task != null) {
        renaming?.let { draft ->
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text("Rename task") },
                text = {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { renaming = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.rename(draft)
                            renaming = null
                        },
                        enabled = draft.isNotBlank(),
                    ) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
            )
        }

        if (pickingMatter) {
            MatterSheet(
                matters = state.matters,
                currentId = task.projectId,
                onDismiss = { pickingMatter = false },
                onPick = {
                    viewModel.setMatter(it)
                    pickingMatter = false
                },
                onCreate = {
                    viewModel.createMatter(it)
                    pickingMatter = false
                },
            )
        }

        if (editingWhen) {
            WhenSheet(
                dueAt = task.dueAt,
                reminderAt = task.reminderAt,
                onDismiss = { editingWhen = false },
                onSave = { due, reminder ->
                    viewModel.setWhen(due, reminder)
                    editingWhen = false
                },
            )
        }
    }
}

/** The task's date, time and reminder, edited in a sheet over the task. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhenSheet(
    dueAt: Long?,
    reminderAt: Long?,
    onDismiss: () -> Unit,
    onSave: (Long?, Long?) -> Unit,
) {
    val now = System.currentTimeMillis()
    var due by remember { mutableStateOf(dueAt) }
    var choice by remember { mutableStateOf(SmartReminder.describe(reminderAt, dueAt, now)) }
    // An existing reminder that no choice describes - set by a snooze, say -
    // is kept as it is unless the person touches the reminder row.
    var touched by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            Text("When", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(Space.step))
            WhenFields(
                dueAt = due,
                onDueAt = {
                    due = it
                    touched = true
                },
                reminder = choice,
                onReminder = {
                    choice = it
                    touched = true
                },
            )
            Spacer(Modifier.height(Space.step))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        val reminder = if (touched) {
                            SmartReminder.resolve(choice, due, System.currentTimeMillis())
                        } else {
                            reminderAt
                        }
                        onSave(due, reminder)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Save") }
            }
        }
    }
}

/**
 * Which matter the task belongs to: an existing one, a new one, or none.
 * The model files most captured tasks itself; this is for when it guessed
 * wrong, or for a task typed by hand.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MatterSheet(
    matters: List<ProjectEntity>,
    currentId: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.edge)
                .padding(bottom = Space.section),
        ) {
            Text("Matter", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "An ongoing piece of work - a project, a deal, a hire. Tasks under one are listed together.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.step))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                FilterChip(selected = currentId == null, onClick = { onPick(null) }, label = { Text("None") })
                matters.forEach { m ->
                    FilterChip(selected = currentId == m.id, onClick = { onPick(m.id) }, label = { Text(m.name) })
                }
            }
            Spacer(Modifier.height(Space.step))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_MATTER_NAME) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("New matter") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text("Add") }
            }
        }
    }
}

private const val MAX_MATTER_NAME = ChatContext.MAX_MATTER_NAME

private const val HOUR = 60 * 60 * 1000L

/**
 * One label/value line, at the height of the text and no more.
 *
 * The fixed label column is what makes a stack of these scannable: the values
 * line up, so the eye runs down one column instead of reading every row.
 */
@Composable
private fun Fact(label: String, value: String, valueColor: Color? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.tight),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(104.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** One other task, tappable, with just enough to recognise it by. */
@Composable
private fun RelatedRow(
    title: String,
    meta: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Touch.min)
            .clickable(onClick = onClick)
            .padding(vertical = Space.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(Space.snug))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A small heading, with an optional right-aligned summary of the group. */
@Composable
private fun Label(text: String, trailing: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // v1.40: sentence case and bold, like every section heading now.
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(
                trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The space between one group and the next (v1.40). Groups are told apart by
 * their white cards and bold headings now, so a hairline is no longer needed.
 */
@Composable
private fun Rule() {
    Spacer(Modifier.height(Space.section))
}
